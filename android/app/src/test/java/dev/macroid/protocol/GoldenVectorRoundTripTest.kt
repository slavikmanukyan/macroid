package dev.macroid.protocol

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GoldenVectorRoundTripTest {
    @Test
    fun validVectorsRoundTripWithoutNullsOrMissingDefaults() {
        val dir = findValidVectorsDir()
        val files = dir.listFiles { file -> file.extension == "json" }!!.sortedBy { it.name }
        assertTrue("expected golden vectors in $dir", files.isNotEmpty())

        for (file in files) {
            val root = MacroidJson.format.parseToJsonElement(file.readText()).jsonObject
            val schema = root.getValue("schema").jsonPrimitive.content
            val document = root.getValue("document")
            val encoded = encodeDocument(schema, document.jsonObject, document.toString())
            assertFalse("${file.name} emitted explicit null: $encoded", encoded.contains(":null"))
            assertDefaultsPresent(schema, encoded, file.name)
            // Decode again to ensure the encoded form is still accepted.
            encodeDocument(schema, MacroidJson.format.parseToJsonElement(encoded).jsonObject, encoded)
        }
    }

    @Test
    fun envelopeRejectsUnknownTopLevelField() {
        val raw = """
            {"version":1,"id":"550e8400-e29b-41d4-a716-446655440000","type":"ping",
             "timestamp":"2026-12-19T13:00:00.000Z",
             "sourceDeviceId":"aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
             "payload":{"nonce":"33333333-3333-4333-8333-333333333333"},
             "debug":true}
        """.trimIndent()
        var threw = false
        try {
            MacroidJson.decodeEnvelope(raw)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    private fun encodeDocument(schema: String, document: JsonObject, raw: String): String {
        return when (schema) {
            "envelope" -> {
                val envelope = MacroidJson.decodeEnvelope(raw)
                MacroidJson.format.encodeToString(Envelope.serializer(), envelope)
            }
            "clipboard.update" -> roundTrip(document, ClipboardUpdate.serializer())
            "clipboard.image" -> roundTrip(document, ClipboardImage.serializer())
            "clipboard.image.cancel" -> roundTrip(document, ClipboardImageCancel.serializer())
            "clipboard.ack" -> roundTrip(document, ClipboardAck.serializer())
            "clipboard.request" -> roundTrip(document, ClipboardRequest.serializer())
            "notification.post" -> roundTrip(document, NotificationPost.serializer())
            "notification.dismiss" -> roundTrip(document, NotificationDismiss.serializer())
            "notification.action" -> roundTrip(document, NotificationActionInvoke.serializer())
            "action.invoke" -> roundTrip(document, ActionInvoke.serializer())
            "action.result" -> roundTrip(document, ActionResult.serializer())
            "device.hello" -> roundTrip(document, DeviceHello.serializer())
            "ping", "pong" -> roundTrip(document, Heartbeat.serializer())
            "pairing.qr" -> roundTrip(document, PairingQr.serializer())
            "pairing.request" -> roundTrip(document, PairingRequest.serializer())
            "pairing.response" -> roundTrip(document, PairingResponse.serializer())
            "health" -> roundTrip(document, HealthResponse.serializer())
            "file.drop.offer" -> roundTrip(document, FileDropOffer.serializer())
            "file.drop.accept" -> roundTrip(document, FileDropAccept.serializer())
            "file.drop.chunk" -> roundTrip(document, FileDropChunk.serializer())
            "file.drop.complete" -> roundTrip(document, FileDropComplete.serializer())
            "file.drop.cancel" -> roundTrip(document, FileDropCancel.serializer())
            "screen.start" -> roundTrip(document, ScreenStart.serializer())
            "screen.stop" -> roundTrip(document, ScreenStop.serializer())
            "screen.status" -> roundTrip(document, ScreenStatus.serializer())
            "screen.frame" -> roundTrip(document, ScreenFrame.serializer())
            "terminal.run" -> roundTrip(document, TerminalRun.serializer())
            "terminal.stop" -> roundTrip(document, TerminalStop.serializer())
            "terminal.output" -> roundTrip(document, TerminalOutput.serializer())
            "terminal.status" -> roundTrip(document, TerminalStatus.serializer())
            "screen.control" -> roundTrip(document, ScreenControl.serializer())
            "screen.control.status" -> roundTrip(document, ScreenControlStatus.serializer())
            "screen.pointer" -> roundTrip(document, ScreenPointer.serializer())
            "screen.key" -> roundTrip(document, ScreenKey.serializer())
            "file.drop.ack" -> roundTrip(document, FileDropAck.serializer())
            "file.list" -> roundTrip(document, FileListRequest.serializer())
            "file.list.result" -> roundTrip(document, FileListResult.serializer())
            "file.pull" -> roundTrip(document, FilePullRequest.serializer())
            "file.rename" -> roundTrip(document, FileRenameRequest.serializer())
            "file.delete" -> roundTrip(document, FileDeleteRequest.serializer())
            "file.mutate.result" -> roundTrip(document, FileMutateResult.serializer())
            else -> error("unhandled schema $schema")
        }
    }

    private fun <T> roundTrip(document: JsonObject, serializer: kotlinx.serialization.KSerializer<T>): String {
        val decoded = MacroidJson.format.decodeFromJsonElement(serializer, document)
        return MacroidJson.format.encodeToString(serializer, decoded)
    }

    private fun assertDefaultsPresent(schema: String, encoded: String, name: String) {
        val obj = MacroidJson.format.parseToJsonElement(encoded).jsonObject
        when (schema) {
            "envelope" -> {
                assertTrue("$name missing version", obj.containsKey("version"))
                assertTrue(obj.getValue("version").jsonPrimitive.int == 1)
            }
            "clipboard.update" -> {
                assertTrue("$name missing mimeType", obj.containsKey("mimeType"))
            }
            "pairing.qr" -> {
                assertTrue("$name missing version", obj.containsKey("version"))
                assertTrue("$name missing port", obj.containsKey("port"))
            }
            "pairing.request" -> {
                assertTrue("$name missing platform", obj.containsKey("platform"))
            }
            "pairing.response", "health", "device.hello" -> {
                assertTrue("$name missing protocolVersion", obj.containsKey("protocolVersion"))
            }
        }
        if (schema == "device.hello") {
            obj["limits"]?.jsonObject?.let { limits ->
                assertFalse(limits.containsKey("unused"))
            }
        }
        obj["sensitive"]?.jsonPrimitive?.boolean
        obj["originApp"]?.jsonPrimitive?.contentOrNull
    }

    private fun findValidVectorsDir(): File {
        var dir = File(System.getProperty("user.dir") ?: ".")
        repeat(8) {
            val candidate = File(dir, "tests/protocol/vectors/valid")
            if (candidate.isDirectory) return candidate
            dir = dir.parentFile ?: return@repeat
        }
        error("Could not find tests/protocol/vectors/valid from ${System.getProperty("user.dir")}")
    }
}
