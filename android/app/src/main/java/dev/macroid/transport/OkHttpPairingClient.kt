package dev.macroid.transport

import dev.macroid.protocol.CAPABILITIES_PATH
import dev.macroid.protocol.DeviceHello
import dev.macroid.protocol.HEALTH_PATH
import dev.macroid.protocol.HealthResponse
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.PAIR_PATH
import dev.macroid.protocol.PairingRequest
import dev.macroid.protocol.PairingResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

/**
 * OkHttp HTTP client for health, pairing, capabilities, and unpair.
 *
 * Every request runs [CleartextPolicy] first. Successful [pair] writes the
 * returned token through [TokenStore]. Raw tokens are never logged.
 */
class OkHttpPairingClient(
    private val tokenStore: TokenStore,
    httpClient: OkHttpClient = OkHttpClients.http(),
    private val cleartext: CleartextPolicy = AndroidCleartext
) : PairingClient {
    private val httpClient: OkHttpClient = OkHttpClients.harden(httpClient)

    override suspend fun health(endpoint: PeerEndpoint): Boolean {
        val document = fetchHealth(endpoint)
        return document.protocolVersion == 1 &&
            (document.status == "ok" || document.status == "degraded")
    }

    suspend fun fetchHealth(endpoint: PeerEndpoint): HealthResponse {
        val body = get(endpoint, HEALTH_PATH, token = null)
        return decode(body, HealthResponse.serializer())
    }

    override suspend fun pair(endpoint: PeerEndpoint, request: PairingRequest): PairingResponse {
        val payload = MacroidJson.format.encodeToString(PairingRequest.serializer(), request)
        val body = post(endpoint, PAIR_PATH, payload)
        val response = decode(body, PairingResponse.serializer())
        cleartext.assertAllowed(response.wsUrl)
        AndroidCleartext.rejectQueryToken(response.wsUrl)
        tokenStore.save(DeviceToken(response.deviceToken))
        return response
    }

    suspend fun capabilities(endpoint: PeerEndpoint, token: DeviceToken): DeviceHello {
        val body = get(endpoint, CAPABILITIES_PATH, token)
        return decode(body, DeviceHello.serializer())
    }

    suspend fun capabilities(endpoint: PeerEndpoint): DeviceHello {
        val token = tokenStore.load() ?: throw TransportException.Unauthorized()
        return capabilities(endpoint, token)
    }

    override suspend fun unpair(endpoint: PeerEndpoint, token: DeviceToken) {
        delete(endpoint, PAIR_PATH, token)
        tokenStore.clear()
    }

    private suspend fun get(endpoint: PeerEndpoint, path: String, token: DeviceToken?): String {
        val url = httpUrl(endpoint, path)
        val builder = Request.Builder().url(url).get()
        if (token != null) {
            builder.header(AUTHORIZATION, token.authorizationHeader)
        }
        return execute(builder.build(), path, expectNoContent = false)
    }

    private suspend fun post(endpoint: PeerEndpoint, path: String, json: String): String {
        val url = httpUrl(endpoint, path)
        val request = Request.Builder()
            .url(url)
            .post(json.toRequestBody(JSON))
            .header("Content-Type", "application/json")
            .build()
        return execute(request, path, expectNoContent = false)
    }

    private suspend fun delete(endpoint: PeerEndpoint, path: String, token: DeviceToken) {
        val url = httpUrl(endpoint, path)
        val request = Request.Builder()
            .url(url)
            .delete()
            .header(AUTHORIZATION, token.authorizationHeader)
            .build()
        execute(request, path, expectNoContent = true)
    }

    private fun httpUrl(endpoint: PeerEndpoint, path: String): String {
        AndroidCleartext.requireEndpoint(endpoint, "http")
        val url = endpoint.httpBase + path
        cleartext.assertAllowed(url)
        return url
    }

    private suspend fun execute(
        request: Request,
        path: String,
        expectNoContent: Boolean
    ): String = withContext(Dispatchers.IO) {
        val response = try {
            httpClient.newCall(request).execute()
        } catch (error: TransportException) {
            throw error
        } catch (error: Exception) {
            throw mapIoFailure(error)
        }
        response.use { handleResponse(it, path, expectNoContent) }
    }

    private fun handleResponse(response: Response, path: String, expectNoContent: Boolean): String {
        val raw = readCappedBody(response)
        when (response.code) {
            200 -> return raw
            204 -> if (expectNoContent) return ""
            400 -> throw TransportException.PairingInvalidPayload()
            401 -> {
                if (path == PAIR_PATH) throw TransportException.PairingInvalidCode()
                throw TransportException.Unauthorized()
            }
            403 -> throw TransportException.NotOnTailnet()
            409 -> throw TransportException.AlreadyPaired()
            429 -> throw TransportException.PairingRateLimited(parseRetryAfter(response, raw))
        }
        if (response.isSuccessful) return raw
        throw TransportException.HttpFailure(response.code, path)
    }

    private fun parseRetryAfter(response: Response, body: String): Int? {
        response.header("Retry-After")?.toIntOrNull()?.let { return it }
        return try {
            val obj = MacroidJson.format.parseToJsonElement(body).jsonObject
            obj["retryAfter"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
                ?: obj["retryAfterSeconds"]?.jsonPrimitive?.contentOrNull?.toIntOrNull()
        } catch (_: Exception) {
            null
        }
    }

    private fun <T> decode(raw: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        return try {
            MacroidJson.decodeJson(raw, serializer)
        } catch (error: Exception) {
            throw TransportException.ProtocolError("response JSON was invalid")
        }
    }

    private fun readCappedBody(response: Response, maxBytes: Int = MAX_HTTP_RESPONSE_BYTES): String {
        val body = response.body ?: return ""
        val source = body.source()
        source.request(maxBytes + 1L)
        if (source.buffer.size > maxBytes) {
            throw TransportException.ProtocolError("response body too large")
        }
        return source.readUtf8()
    }

    private fun mapIoFailure(error: Exception): TransportException {
        val text = error.message.orEmpty()
        if (text.contains("CLEARTEXT", ignoreCase = true)) {
            val host = error.message?.let { extractHostHint(it) } ?: "this host"
            return TransportException.CleartextNotAllowed(host, "http")
        }
        return TransportException.ConnectionFailed(error)
    }

    private fun extractHostHint(message: String): String? {
        val match = Regex("(?i)(?:http://|ws://)?(\\[[^\\]]+\\]|[A-Za-z0-9._:-]+)").find(message)
        return match?.groupValues?.getOrNull(1)
    }

    companion object {
        private val JSON = "application/json; charset=utf-8".toMediaType()
        const val AUTHORIZATION = "Authorization"
        const val MAX_HTTP_RESPONSE_BYTES = 65_536
    }
}
