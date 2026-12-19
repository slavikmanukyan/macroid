package dev.macroid.actions

import dev.macroid.i18n.XmlStringCatalog
import dev.macroid.protocol.ActionInvoke
import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.QuickActions
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickActionClientTest {
    private val strings = XmlStringCatalog.resolver()

    @Test
    fun rejectsUnknownActionWithoutSending() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val client = client(sent, connected = true)
        val outcome = client.invoke("run_shell")
        assertTrue(outcome is QuickActionOutcome.LocalReject)
        assertEquals("unknown_action", (outcome as QuickActionOutcome.LocalReject).reason)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun rejectsNonHttpOpenUrlWithoutSending() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val client = client(sent, connected = true)
        for (url in listOf("file:///tmp/notes.txt", "javascript:alert(1)", "ssh://example.com", "macroid://pair")) {
            val outcome = client.invoke(QuickActions.OPEN_URL, url)
            assertTrue(url, outcome is QuickActionOutcome.LocalReject)
            assertEquals("invalid_url", (outcome as QuickActionOutcome.LocalReject).reason)
        }
        assertTrue(sent.isEmpty())
    }

    @Test
    fun disconnectedWhenSocketIsDown() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val client = client(sent, connected = false)
        val outcome = client.invoke(QuickActions.LOCK_MAC)
        assertEquals(QuickActionOutcome.Disconnected, outcome)
        assertTrue(sent.isEmpty())
    }

    @Test
    fun invokeResultRoundTripSurfacesDeniedAndOk() = runBlocking {
        val sent = mutableListOf<Envelope>()
        val client = client(sent, connected = true)

        val denied = async {
            client.invoke(QuickActions.TOGGLE_MUTE)
        }
        yield()
        val deniedInvoke = MacroidJson.decodePayload<ActionInvoke>(sent.single().payload)
        assertEquals(QuickActions.TOGGLE_MUTE, deniedInvoke.action)
        client.onResult(
            ActionResult(
                messageId = sent.single().id,
                action = QuickActions.TOGGLE_MUTE,
                status = ActionResult.DENIED,
                error = "not_allowlisted"
            )
        )
        val deniedOutcome = denied.await() as QuickActionOutcome.Completed
        assertEquals(ActionResult.DENIED, deniedOutcome.result.status)
        assertTrue(QuickActionFeedback.fromResult(strings, deniedOutcome.result).contains("denied on Mac"))

        sent.clear()
        val ok = async {
            client.invoke(QuickActions.OPEN_URL, "https://example.com/docs")
        }
        yield()
        val open = MacroidJson.decodePayload<ActionInvoke>(sent.single().payload)
        assertEquals("https://example.com/docs", open.args?.url)
        assertEquals(MessageTypes.ACTION_INVOKE, sent.single().type)
        client.onResult(
            ActionResult(
                messageId = sent.single().id,
                action = QuickActions.OPEN_URL,
                status = ActionResult.OK
            )
        )
        val okOutcome = ok.await() as QuickActionOutcome.Completed
        assertEquals(ActionResult.OK, okOutcome.result.status)
        assertEquals("Open URL succeeded", QuickActionFeedback.fromResult(strings, okOutcome.result))
    }

    private fun client(sent: MutableList<Envelope>, connected: Boolean) = QuickActionClient(
        localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
        send = { envelope ->
            sent += envelope
            true
        },
        isConnected = { connected },
        clockIso = { "2026-12-19T13:00:00.000Z" },
        idFactory = { "550e8400-e29b-41d4-a716-446655440210" },
        timeoutMs = 1_000
    )
}
