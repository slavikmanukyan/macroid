package dev.macroid.protocol

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.buildJsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageRouterTest {
    @Test
    fun namespaceParsing() {
        assertEquals("clipboard", MessageRouter.namespaceOf("clipboard.update"))
        assertEquals("file", MessageRouter.namespaceOf("file.drop.offer"))
        assertEquals("ping", MessageRouter.namespaceOf("ping"))
        assertEquals("device", MessageRouter.namespaceOf("device.hello"))
        assertEquals("screen", MessageRouter.namespaceOf("screen.frame"))
        assertEquals("terminal", MessageRouter.namespaceOf("terminal.run"))
    }

    @Test
    fun unknownNamespaceIsIgnored() = runBlocking {
        val router = MessageRouter()
        router.dispatch(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440000",
                type = "notification.post",
                timestamp = "2026-12-19T13:00:00.000Z",
                sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                payload = buildJsonObject { }
            )
        )
        assertTrue(router.registeredNamespaces().isEmpty())
    }
}
