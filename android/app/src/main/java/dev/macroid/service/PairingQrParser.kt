package dev.macroid.service

import dev.macroid.protocol.DEFAULT_PORT
import dev.macroid.protocol.JsonLimits
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.PROTOCOL_VERSION
import dev.macroid.protocol.PairingQr
import dev.macroid.transport.QrParser
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Parses a pairing QR JSON payload or `macroid://pair` deep link into [PairingQr].
 * Host and code validation stay in the UI pairing validator.
 */
class PairingQrParser : QrParser {
    override fun parse(raw: String): PairingQr {
        val trimmed = raw.trim()
        require(trimmed.isNotEmpty()) { "empty pairing payload" }
        return if (trimmed.startsWith("macroid:", ignoreCase = true)) {
            parseUri(trimmed)
        } else {
            parseJson(trimmed)
        }
    }

    private fun parseJson(raw: String): PairingQr {
        JsonLimits.assertSafe(raw)
        val qr = MacroidJson.format.decodeFromString(PairingQr.serializer(), raw)
        require(qr.version == PROTOCOL_VERSION) { "unsupported pairing version" }
        require(qr.pairingCode.matches(CODE)) { "pairing code must be 6 digits" }
        require(qr.host.isNotBlank()) { "pairing host missing" }
        return qr
    }

    private fun parseUri(raw: String): PairingQr {
        val query = raw.substringAfter('?', missingDelimiterValue = "")
        require(query.isNotEmpty()) { "pairing URI missing query" }
        val params = query.split('&').mapNotNull { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@mapNotNull null
            val key = decode(part.substring(0, idx))
            val value = decode(part.substring(idx + 1))
            key to value
        }.toMap()
        val version = params["v"]?.toIntOrNull() ?: PROTOCOL_VERSION
        require(version == PROTOCOL_VERSION) { "unsupported pairing version" }
        val host = params["host"]?.trim().orEmpty()
        val code = params["code"]?.trim().orEmpty()
        val deviceId = params["deviceId"]?.trim().orEmpty()
        val port = params["port"]?.toIntOrNull() ?: DEFAULT_PORT
        require(host.isNotEmpty()) { "pairing host missing" }
        require(code.matches(CODE)) { "pairing code must be 6 digits" }
        require(deviceId.isNotEmpty()) { "pairing deviceId missing" }
        return PairingQr(
            version = version,
            host = host,
            port = port,
            pairingCode = code,
            deviceId = deviceId,
            expiresAt = params["expiresAt"]
        )
    }

    private fun decode(value: String): String =
        URLDecoder.decode(value, StandardCharsets.UTF_8.name())

    companion object {
        private val CODE = Regex("^[0-9]{6}$")
    }
}
