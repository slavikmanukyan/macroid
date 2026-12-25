package dev.macroid.discovery

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.JsonLimits
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.PROTOCOL_VERSION
import dev.macroid.protocol.PairingQr
import dev.macroid.transport.QrParser
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

class DiscoveryException(message: String) : IllegalArgumentException(message)

/**
 * Validated pairing bootstrap extracted from a QR / deep-link payload.
 *
 * [requiresTls] is true when Android cannot open cleartext `ws://` to [host].
 */
data class PairingPayload(
    val version: Int = PROTOCOL_VERSION,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val pairingCode: String,
    val name: String? = null,
    val tls: Boolean = false,
    val deviceId: String? = null,
    val expiresAt: String? = null,
    val requiresTls: Boolean = DiscoveryHosts.requiresTlsOnAndroid(host)
) {
    fun toPairingQr(): PairingQr {
        val id = deviceId ?: throw DiscoveryException("QR payload is missing deviceId")
        return PairingQr(
            version = version,
            host = host,
            port = port,
            pairingCode = pairingCode,
            deviceId = id,
            expiresAt = expiresAt
        )
    }
}

/**
 * Parses `macroid://pair?...` URIs and protocol JSON QR documents.
 */
class PairingQrParser {
    fun parse(raw: String): PairingPayload {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw DiscoveryException("Empty pairing payload")
        return when {
            trimmed.startsWith("{") -> parseJson(trimmed)
            else -> parseUri(trimmed)
        }
    }

    fun parseUri(raw: String): PairingPayload {
        val trimmed = raw.trim()
        val schemeSep = trimmed.indexOf("://")
        if (schemeSep <= 0) throw DiscoveryException("Pairing URI must use macroid://pair")
        val scheme = trimmed.substring(0, schemeSep)
        if (!scheme.equals("macroid", ignoreCase = true)) {
            throw DiscoveryException("Pairing URI must use the macroid scheme")
        }

        val rest = trimmed.substring(schemeSep + 3)
        if (rest.contains('#') || rest.contains('@') || rest.contains('\\')) {
            throw DiscoveryException("Pairing URI contains forbidden characters")
        }

        val queryIndex = rest.indexOf('?')
        val authority = if (queryIndex >= 0) rest.substring(0, queryIndex) else rest
        val query = if (queryIndex >= 0) rest.substring(queryIndex + 1) else ""
        val hostPath = authority.trimEnd('/')
        if (!hostPath.equals("pair", ignoreCase = true)) {
            throw DiscoveryException("Pairing URI host must be pair")
        }
        if (query.isEmpty()) throw DiscoveryException("Pairing URI is missing query parameters")

        val params = parseQuery(query)
        return buildPayload(
            versionRaw = params["v"] ?: params["version"],
            hostRaw = params["host"],
            portRaw = params["port"],
            codeRaw = params["code"] ?: params["pairingCode"],
            nameRaw = params["name"],
            tlsRaw = params["tls"],
            deviceIdRaw = params["deviceId"] ?: params["deviceid"],
            expiresAtRaw = params["expiresAt"] ?: params["expiresat"]
        )
    }

    fun parseJson(raw: String): PairingPayload {
        val element = try {
            JsonLimits.assertSafe(raw)
            MacroidJson.format.parseToJsonElement(raw)
        } catch (_: Exception) {
            throw DiscoveryException("Pairing JSON is not valid")
        }
        val obj = element as? JsonObject ?: throw DiscoveryException("Pairing JSON must be an object")
        return buildPayload(
            versionRaw = obj.stringOrNumber("version"),
            hostRaw = obj.string("host"),
            portRaw = obj.stringOrNumber("port"),
            codeRaw = obj.string("pairingCode") ?: obj.string("code"),
            nameRaw = obj.string("name"),
            tlsRaw = obj.tlsValue(),
            deviceIdRaw = obj.string("deviceId"),
            expiresAtRaw = obj.string("expiresAt")
        )
    }

    private fun buildPayload(
        versionRaw: String?,
        hostRaw: String?,
        portRaw: String?,
        codeRaw: String?,
        nameRaw: String?,
        tlsRaw: String?,
        deviceIdRaw: String?,
        expiresAtRaw: String?
    ): PairingPayload {
        val version = versionRaw?.let { parsePositiveInt(it, "version") } ?: PROTOCOL_VERSION
        if (version != PROTOCOL_VERSION) throw DiscoveryException("Unsupported pairing version")

        val hostInput = hostRaw?.trim().orEmpty()
        if (hostInput.isEmpty()) throw DiscoveryException("Pairing host is required")
        if (hostInput.any { it.isWhitespace() } || hostInput.contains('/') || hostInput.contains('@') || hostInput.contains('%')) {
            throw DiscoveryException("Pairing host is malformed")
        }
        val host = DiscoveryHosts.normalizeHost(hostInput)
        if (!DiscoveryHosts.isTailscaleHost(host)) {
            throw DiscoveryException("Pairing host must be a Tailscale MagicDNS, CGNAT, or ULA address")
        }

        val port = if (portRaw.isNullOrBlank()) {
            DEFAULT_PORT
        } else {
            parsePositiveInt(portRaw, "port")
        }
        if (!DiscoveryHosts.isValidPort(port)) throw DiscoveryException("Pairing port is invalid")

        val code = codeRaw?.trim().orEmpty()
        if (!DiscoveryHosts.isPairingCode(code)) {
            throw DiscoveryException("Pairing code must be exactly 6 digits")
        }

        val name = nameRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (name != null && (name.length > 64 || name.any { it.isISOControl() })) {
            throw DiscoveryException("Pairing name is invalid")
        }

        val tls = parseTls(tlsRaw)
        val deviceId = deviceIdRaw?.trim()?.takeIf { it.isNotEmpty() }
        if (deviceId != null && !DiscoveryHosts.isDeviceId(deviceId)) {
            throw DiscoveryException("Pairing deviceId is invalid")
        }

        val requiresTls = tls || DiscoveryHosts.requiresTlsOnAndroid(host)
        return PairingPayload(
            version = version,
            host = host,
            port = port,
            pairingCode = code,
            name = name,
            tls = tls,
            deviceId = deviceId,
            expiresAt = expiresAtRaw?.trim()?.takeIf { it.isNotEmpty() },
            requiresTls = requiresTls
        )
    }

    private fun parseQuery(query: String): Map<String, String> {
        val params = linkedMapOf<String, String>()
        for (part in query.split('&')) {
            if (part.isEmpty()) continue
            val eq = part.indexOf('=')
            val rawKey = if (eq >= 0) part.substring(0, eq) else part
            val rawValue = if (eq >= 0) part.substring(eq + 1) else ""
            val key = urlDecode(rawKey)
            val value = urlDecode(rawValue)
            if (key.isEmpty()) throw DiscoveryException("Pairing URI has an empty query key")
            val canonical = canonicalQueryKey(key)
            if (params.containsKey(canonical)) {
                throw DiscoveryException("Pairing URI has a duplicate query parameter")
            }
            params[canonical] = value
        }
        return params
    }

    private fun canonicalQueryKey(key: String): String = when (key.lowercase()) {
        "v", "version" -> "v"
        "host" -> "host"
        "port" -> "port"
        "code", "pairingcode" -> "code"
        "name" -> "name"
        "tls" -> "tls"
        "deviceid" -> "deviceId"
        "expiresat" -> "expiresAt"
        else -> key
    }

    private fun parsePositiveInt(raw: String, field: String): Int {
        if (raw.isEmpty() || raw.any { !it.isDigit() }) {
            throw DiscoveryException("Pairing $field is invalid")
        }
        if (raw.length > 1 && raw.startsWith('0')) {
            throw DiscoveryException("Pairing $field is invalid")
        }
        return raw.toIntOrNull() ?: throw DiscoveryException("Pairing $field is invalid")
    }

    private fun parseTls(raw: String?): Boolean {
        if (raw.isNullOrBlank()) return false
        return when (raw.trim().lowercase()) {
            "1", "true", "yes" -> true
            "0", "false", "no" -> false
            else -> throw DiscoveryException("Pairing tls flag is invalid")
        }
    }

    private fun urlDecode(value: String): String = try {
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())
    } catch (_: Exception) {
        throw DiscoveryException("Pairing URI query is not valid encoding")
    }

    private fun JsonObject.string(key: String): String? =
        this[key]?.jsonPrimitive?.contentOrNull

    private fun JsonObject.stringOrNumber(key: String): String? {
        val primitive = this[key]?.jsonPrimitive ?: return null
        primitive.intOrNull?.let { return it.toString() }
        return primitive.contentOrNull
    }

    private fun JsonObject.tlsValue(): String? {
        val primitive = this["tls"]?.jsonPrimitive ?: return null
        primitive.booleanOrNull?.let { return it.toString() }
        return primitive.contentOrNull
    }
}

/** Transport [QrParser] adapter. Protocol QR documents require `deviceId`. */
class MacroidQrParser(
    private val parser: PairingQrParser = PairingQrParser()
) : QrParser {
    override fun parse(raw: String): PairingQr = parser.parse(raw).toPairingQr()
}
