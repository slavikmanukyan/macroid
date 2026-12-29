package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardImageChunks
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.PreparedClipboardImage
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.util.Base64

class ClipboardImageEngineTest {
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg=="
    )

    @Test
    fun inboundImageWritesClipboardAndSuppressesEcho() = runBlocking {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(clipboard, phone, clock = { Instant.parse("2026-12-19T13:00:00.000Z") })
        val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
        val chunk = ClipboardImageChunks.split(image).single()
        val ack = engine.applyInboundImage(
            messageId = "550e8400-e29b-41d4-a716-446655440030",
            timestamp = "2026-12-19T13:00:02.000Z",
            sourceDeviceId = mac,
            image = chunk,
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, ack.status)
        assertNotNull(clipboard.image)
        var emitted = 0
        engine.onImageOutbound = { _, _ -> emitted += 1 }
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(0, emitted)
        assertEquals(image.sha256, engine.lastRemoteAppliedHash)
    }

    @Test
    fun sensitiveImageIsRejectedWhenSyncSensitiveOff() = runBlocking {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(clipboard, phone)
        val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
        val chunk = ClipboardImageChunks.split(image, sensitive = true).single()
        val ack = engine.applyInboundImage(
            "550e8400-e29b-41d4-a716-446655440030",
            "2026-12-19T13:00:02.000Z",
            mac,
            chunk,
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, ack.status)
        assertEquals(ClipboardEngine.REASON_SENSITIVE_BLOCKED, ack.reason)
        assertNull(clipboard.image)
    }

    @Test
    fun htmlIsIgnoredWhenMediaSyncOff() {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(clipboard, phone, clock = { Instant.parse("2026-12-19T13:00:00.000Z") })
        engine.syncMedia = false
        val update = ClipboardUpdate.utf8Text("hello", html = "<b>hello</b>")
        val ack = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440030",
            timestamp = "2026-12-19T13:00:02.000Z",
            sourceDeviceId = mac,
            update = update.copy(htmlSha256 = "deadbeef", htmlByteLength = 1),
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, ack.status)
        assertEquals("hello", clipboard.text)
        assertNull(clipboard.html)
    }

    @Test
    fun inboundImageRejectsMagicByteMismatch() = runBlocking {
        val clipboard = FakeClipboardAccess()
        val engine = ClipboardEngine(clipboard, phone)
        val image = PreparedClipboardImage(png, "image/jpeg", 1, 1, ClipboardDigest.sha256(png))
        val chunk = ClipboardImageChunks.split(image).single()
        val ack = engine.applyInboundImage(
            "550e8400-e29b-41d4-a716-446655440030",
            "2026-12-19T13:00:02.000Z",
            mac,
            chunk,
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, ack.status)
        assertEquals(ClipboardEngine.REASON_UNSUPPORTED_MIME, ack.reason)
        assertNull(clipboard.image)
    }

    @Test
    fun localSensitiveImageIsNotSnapshotted() = runBlocking {
        val clipboard = FakeClipboardAccess()
        clipboard.itemCount = 1
        clipboard.sensitive = true
        clipboard.image = LocalClipboardImage(png, "image/png", 1, 1)
        val engine = ClipboardEngine(clipboard, phone)
        assertNull(engine.snapshotImageForRequest())
    }

    @Test
    fun awaitingImagePushReadsTheSuspendSnapshot() = runBlocking {
        val clipboard = FakeClipboardAccess()
        clipboard.itemCount = 1
        clipboard.image = LocalClipboardImage(png, "image/png", 1, 1)
        val engine = ClipboardEngine(clipboard, phone, clock = { Instant.parse("2026-12-19T13:00:00.000Z") })
        var emitted = 0
        engine.onImageOutbound = { _, _ -> emitted += 1 }
        engine.requestPushAwaitingImage(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, emitted)
        assertNotNull(engine.snapshotImageForRequest())
    }

    @Test
    fun pressingPushResendsAnImageTheFocusCheckAlreadySaw() = runBlocking {
        val engine = engineWithLocalImage()
        var emitted = 0
        engine.onImageOutbound = { _, _ -> emitted += 1 }
        engine.requestPushAwaitingImage(ClipboardPushReason.APP_FOCUS)
        engine.requestPushAwaitingImage(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, emitted)
        val image = requireNotNull(engine.snapshotImageForRequest())
        assertTrue(engine.pushImageExplicitly(image, ClipboardPushReason.APP_FOCUS))
        assertTrue(engine.pushImageExplicitly(image, ClipboardPushReason.QUICK_SETTINGS_TILE))
        assertEquals(3, emitted)
    }

    @Test
    fun focusCheckRetriesAnImageThatNeverReachedTheMac() = runBlocking {
        val engine = engineWithLocalImage()
        var emitted = 0
        engine.onImageOutbound = { image, _ ->
            emitted += 1
            engine.forgetUnsentImage(image.sha256)
        }
        engine.requestPushAwaitingImage(ClipboardPushReason.APP_FOCUS)
        engine.requestPushAwaitingImage(ClipboardPushReason.APP_FOCUS)
        assertEquals(2, emitted)
    }

    @Test
    fun pressingPushDoesNotSendTheMacItsOwnImage() = runBlocking {
        val engine = ClipboardEngine(FakeClipboardAccess(), phone)
        val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
        engine.applyInboundImage(
            "550e8400-e29b-41d4-a716-446655440030",
            "2026-12-19T13:00:02.000Z",
            mac,
            ClipboardImageChunks.split(image).single(),
        )
        var emitted = 0
        engine.onImageOutbound = { _, _ -> emitted += 1 }
        assertFalse(engine.pushImageExplicitly(image, ClipboardPushReason.APP_FOCUS))
        assertEquals(0, emitted)
    }

    private fun engineWithLocalImage(): ClipboardEngine {
        val clipboard = FakeClipboardAccess()
        clipboard.itemCount = 1
        clipboard.image = LocalClipboardImage(png, "image/png", 1, 1)
        return ClipboardEngine(clipboard, phone, clock = { Instant.parse("2026-12-19T13:00:00.000Z") })
    }
}
