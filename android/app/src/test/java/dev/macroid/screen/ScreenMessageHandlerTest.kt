package dev.macroid.screen

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.ScreenControl
import dev.macroid.protocol.ScreenControlStatus
import dev.macroid.protocol.ScreenKey
import dev.macroid.protocol.ScreenPointer
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenMessageHandlerTest {
    @Test
    fun inboundControlStatusReachesCallback() = runBlocking {
        var status: ScreenControlStatus? = null
        val handler = ScreenMessageHandler(
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            send = {},
            onStatus = {},
            onFrame = { _, _ -> },
            onControlStatus = { status = it }
        )
        handler.handle(
            envelope(
                MessageTypes.SCREEN_CONTROL_STATUS,
                ScreenControlStatus(state = ScreenControlStatus.READY),
                ScreenControlStatus.serializer()
            )
        )
        assertEquals(ScreenControlStatus.READY, status?.state)
    }

    @Test
    fun sendControlPointerAndKeyUseScreenNamespace() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val handler = ScreenMessageHandler(
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            send = { sent += it },
            onStatus = {},
            onFrame = { _, _ -> }
        )
        handler.sendControl(true)
        handler.sendPointer(ScreenPointer(action = ScreenPointer.CLICK, x = 0.42, y = 0.31, button = ScreenPointer.LEFT))
        handler.sendKey(ScreenKey(action = ScreenKey.PRESS, key = "Enter"))
        assertEquals(
            listOf(MessageTypes.SCREEN_CONTROL, MessageTypes.SCREEN_POINTER, MessageTypes.SCREEN_KEY),
            sent.map { it.type }
        )
        val control = MacroidJson.format.decodeFromJsonElement(ScreenControl.serializer(), sent[0].payload)
        assertTrue(control.enabled)
    }

    private fun <T> envelope(
        type: String,
        payload: T,
        serializer: kotlinx.serialization.KSerializer<T>
    ): Envelope = Envelope(
        id = "550e8400-e29b-41d4-a716-446655440501",
        type = type,
        timestamp = "2026-12-19T13:00:20.000Z",
        sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        payload = MacroidJson.format.encodeToJsonElement(serializer, payload).jsonObject
    )
}
