package dev.macroid.terminal

import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.TerminalOutput
import dev.macroid.protocol.TerminalStatus
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalMessageHandlerTest {
    @Test
    fun inboundStatusAndOutputReachCallbacks() = runBlocking {
        var status: TerminalStatus? = null
        var output: TerminalOutput? = null
        val handler = TerminalMessageHandler(
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            send = {},
            onStatus = { status = it },
            onOutput = { output = it }
        )
        handler.handle(
            envelope(
                MessageTypes.TERMINAL_STATUS,
                TerminalStatus(
                    commandId = "550e8400-e29b-41d4-a716-446655440401",
                    state = TerminalStatus.RUNNING
                ),
                TerminalStatus.serializer()
            )
        )
        handler.handle(
            envelope(
                MessageTypes.TERMINAL_OUTPUT,
                TerminalOutput(
                    commandId = "550e8400-e29b-41d4-a716-446655440401",
                    stream = TerminalOutput.STDOUT,
                    seq = 0,
                    text = "Darwin\n"
                ),
                TerminalOutput.serializer()
            )
        )
        assertEquals(TerminalStatus.RUNNING, status?.state)
        assertEquals("Darwin\n", output?.text)
    }

    @Test
    fun sendRunUsesTerminalRunType() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val handler = TerminalMessageHandler(
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            send = { sent += it },
            onStatus = {},
            onOutput = {}
        )
        handler.sendRun("550e8400-e29b-41d4-a716-446655440401", "uname -a")
        handler.sendStop("550e8400-e29b-41d4-a716-446655440401")
        assertEquals(MessageTypes.TERMINAL_RUN, sent[0].type)
        assertEquals(MessageTypes.TERMINAL_STOP, sent[1].type)
        assertTrue(sent[0].payload.toString().contains("uname -a"))
    }

    private fun <T> envelope(
        type: String,
        payload: T,
        serializer: kotlinx.serialization.KSerializer<T>
    ): Envelope = Envelope(
        id = "550e8400-e29b-41d4-a716-446655440410",
        type = type,
        timestamp = "2026-12-19T13:00:20.000Z",
        sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
        payload = MacroidJson.format.encodeToJsonElement(serializer, payload).jsonObject
    )
}
