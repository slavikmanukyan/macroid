package dev.macroid.protocol

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.serializer

/**
 * Shared JSON codec for Protocol v1.
 *
 * - [encodeDefaults] so `version`, `mimeType`, `platform`, `port` are always on the wire
 * - [explicitNulls] false so optional fields are omitted rather than `"originApp": null`
 * - [ignoreUnknownKeys] true so unknown **payload** fields are ignored
 *
 * Envelope decoding uses [decodeEnvelope], which rejects unknown top-level keys.
 */
object MacroidJson {
    val format: Json = Json {
        encodeDefaults = true
        explicitNulls = false
        ignoreUnknownKeys = true
        isLenient = false
    }

    private val envelopeKeys = setOf(
        "version", "id", "type", "timestamp", "sourceDeviceId", "payload"
    )

    fun decodeEnvelope(raw: String): Envelope {
        JsonLimits.assertSafe(raw)
        val element = format.parseToJsonElement(raw).jsonObject
        val unknown = element.keys - envelopeKeys
        require(unknown.isEmpty()) { "Unknown envelope fields: $unknown" }
        return format.decodeFromJsonElement(Envelope.serializer(), element)
    }

    fun <T> decodeJson(raw: String, serializer: kotlinx.serialization.KSerializer<T>): T {
        JsonLimits.assertSafe(raw)
        return format.decodeFromString(serializer, raw)
    }

    inline fun <reified T> decodePayload(payload: JsonObject): T =
        format.decodeFromJsonElement(serializer(), payload)
}
