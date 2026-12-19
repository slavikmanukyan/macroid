package dev.macroid.notifications

import dev.macroid.protocol.Capabilities
import dev.macroid.protocol.Envelope
import dev.macroid.protocol.MacroidJson
import dev.macroid.protocol.MessageTypes
import dev.macroid.protocol.NotificationActionInvoke
import dev.macroid.protocol.NotificationDismiss
import dev.macroid.protocol.NotificationPost
import dev.macroid.protocol.REDACTED_NOTIFICATION_TEXT
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.encodeToJsonElement
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationMirrorEngineTest {
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"

    @Test
    fun postsRedactedBodyByDefaultAndSkipsFilteredNotifications() = runBlocking {
        val fixture = Fixture()
        fixture.engine.onPosted(chat())
        fixture.engine.onPosted(chat(packageName = "dev.macroid", key = "own"))
        fixture.engine.onPosted(chat(ongoing = true, key = "ongoing"))
        fixture.engine.onPosted(chat(foregroundService = true, key = "fgs"))
        fixture.engine.onPosted(chat(secret = true, key = "secret"))
        fixture.engine.onPosted(chat(localOnly = true, key = "local"))
        fixture.engine.onPosted(chat(groupSummary = true, key = "group"))

        assertEquals(1, fixture.sent.size)
        val post = MacroidJson.decodePayload<NotificationPost>(fixture.sent.single().payload)
        assertEquals(MessageTypes.NOTIFICATION_POST, fixture.sent.single().type)
        assertTrue(post.redacted)
        assertEquals(REDACTED_NOTIFICATION_TEXT, post.text)
        assertEquals("New message", post.title)
        assertEquals("0|com.example.chat|1|null|10001", post.key)
        assertEquals("Reply", post.actions.single().title)
    }

    @Test
    fun fullTextModeSendsOriginalBody() = runBlocking {
        val fixture = Fixture(fullText = true)
        fixture.engine.onPosted(chat())
        val post = MacroidJson.decodePayload<NotificationPost>(fixture.sent.single().payload)
        assertFalse(post.redacted)
        assertEquals("Meet at the cafe at 3", post.text)
    }

    @Test
    fun doesNotSendWhenMirroringOffOrPeerLacksCapability() = runBlocking {
        val disabled = Fixture(mirroring = false)
        disabled.engine.onPosted(chat())
        assertTrue(disabled.sent.isEmpty())

        val noCap = Fixture(peerCaps = setOf(Capabilities.CLIPBOARD_TEXT))
        noCap.engine.onPosted(chat())
        assertTrue(noCap.sent.isEmpty())
    }

    @Test
    fun localRemovalSendsDismiss() = runBlocking {
        val fixture = Fixture()
        fixture.engine.onPosted(chat())
        fixture.sent.clear()
        fixture.engine.onRemoved(chat().key)
        assertEquals(MessageTypes.NOTIFICATION_DISMISS, fixture.sent.single().type)
        val dismiss = MacroidJson.decodePayload<NotificationDismiss>(fixture.sent.single().payload)
        assertEquals(chat().key, dismiss.key)
    }

    @Test
    fun inboundDismissCancelsAndSuppressesEcho() = runBlocking {
        val fixture = Fixture()
        fixture.engine.onPosted(chat())
        fixture.sent.clear()
        fixture.engine.handleDismiss(NotificationDismiss(chat().key))
        assertEquals(listOf(chat().key), fixture.access.cancelled)
        fixture.engine.onRemoved(chat().key)
        assertTrue(fixture.sent.isEmpty())
    }

    @Test
    fun failedCancelDoesNotSuppressLaterLocalRemoval() = runBlocking {
        val fixture = Fixture()
        fixture.engine.handleDismiss(NotificationDismiss("missing"))
        fixture.engine.onPosted(chat(key = "missing"))
        fixture.sent.clear()
        fixture.engine.onRemoved("missing")
        assertEquals(MessageTypes.NOTIFICATION_DISMISS, fixture.sent.single().type)
    }

    @Test
    fun inboundActionInvokesMatchingPendingIntent() = runBlocking {
        val fixture = Fixture()
        fixture.engine.onPosted(chat())
        fixture.engine.handleAction(
            NotificationActionInvoke(key = chat().key, actionId = "0", replyText = "On my way")
        )
        assertEquals(listOf(Triple(chat().key, "0", "On my way")), fixture.access.invoked)
    }

    @Test
    fun inboundActionIsIgnoredWhenNotificationIsGone() = runBlocking {
        val fixture = Fixture()
        fixture.engine.handleAction(NotificationActionInvoke(key = "missing", actionId = "0"))
        assertTrue(fixture.access.invoked.isEmpty())
    }

    @Test
    fun handlerRoundTripDismissAndAction() = runBlocking {
        val fixture = Fixture()
        fixture.engine.onPosted(chat())
        val handler = NotificationMessageHandler(fixture.engine)
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440031",
                type = MessageTypes.NOTIFICATION_ACTION,
                timestamp = "2026-12-19T13:00:04.000Z",
                sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                payload = MacroidJson.format.encodeToJsonElement(
                    NotificationActionInvoke.serializer(),
                    NotificationActionInvoke(chat().key, "0")
                ).jsonObject
            )
        )
        assertEquals(1, fixture.access.invoked.size)
        handler.handle(
            Envelope(
                id = "550e8400-e29b-41d4-a716-446655440032",
                type = MessageTypes.NOTIFICATION_DISMISS,
                timestamp = "2026-12-19T13:00:05.000Z",
                sourceDeviceId = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
                payload = MacroidJson.format.encodeToJsonElement(
                    NotificationDismiss.serializer(),
                    NotificationDismiss(chat().key)
                ).jsonObject
            )
        )
        assertEquals(listOf(chat().key), fixture.access.cancelled)
    }

    private fun chat(
        key: String = "0|com.example.chat|1|null|10001",
        packageName: String = "com.example.chat",
        ongoing: Boolean = false,
        foregroundService: Boolean = false,
        secret: Boolean = false,
        localOnly: Boolean = false,
        groupSummary: Boolean = false
    ) = NotificationSnapshot(
        key = key,
        packageName = packageName,
        appName = "Example Chat",
        title = "New message",
        text = "Meet at the cafe at 3",
        ongoing = ongoing,
        foregroundService = foregroundService,
        secret = secret,
        localOnly = localOnly,
        groupSummary = groupSummary,
        actions = listOf(NotificationActionSnapshot("0", "Reply", acceptsRemoteInput = true))
    )

    private class Fixture(
        mirroring: Boolean = true,
        fullText: Boolean = false,
        peerCaps: Set<String> = setOf(Capabilities.NOTIFICATION_MIRROR, Capabilities.CLIPBOARD_TEXT)
    ) {
        val sent = mutableListOf<Envelope>()
        val access = InMemoryNotificationAccess()
        val engine = NotificationMirrorEngine(
            ownPackage = "dev.macroid",
            localDeviceId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            mirroringEnabled = { mirroring },
            fullTextEnabled = { fullText },
            peerSupportsMirror = { peerCaps.contains(Capabilities.NOTIFICATION_MIRROR) },
            send = { sent += it },
            access = access,
            clockIso = { "2026-12-19T13:00:00.000Z" },
            idFactory = { "550e8400-e29b-41d4-a716-446655440099" }
        )
    }
}
