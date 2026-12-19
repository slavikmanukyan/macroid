package dev.macroid.actions

import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Test

class ActionResultHandlerTest {
    @Test
    fun deliversDecodedResult() = runBlocking {
        var received: ActionResult? = null
        val handler = ActionResultHandler { received = it }
        val payload = ActionResult(
            messageId = "550e8400-e29b-41d4-a716-446655440210",
            action = "lock_mac",
            status = ActionResult.OK
        )
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440211",
                type = MessageTypes.ACTION_RESULT,
                timestamp = "2026-12-19T13:00:00.015Z",
                sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                payload = MacroidJson.format.encodeToJsonElement(ActionResult.serializer(), payload).jsonObject
            )
        )
        assertEquals(payload, received)
    }
}
