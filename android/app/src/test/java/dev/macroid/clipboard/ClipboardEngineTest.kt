package dev.macroid.clipboard

import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ClipboardLWW
import dev.macroid.protocol.ClipboardSnapshot
import dev.macroid.protocol.ClipboardStamp
import dev.macroid.protocol.ClipboardUpdate
import dev.macroid.protocol.MAX_CLIPBOARD_BYTES
import java.time.Instant
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class ClipboardEngineTest {
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val messageId = "550e8400-e29b-41d4-a716-446655440000"

    private lateinit var clipboard: FakeClipboardAccess
    private lateinit var engine: ClipboardEngine
    private lateinit var outbound: MutableList<ClipboardOutbound>
    private var now: Instant = Instant.parse("2026-12-19T13:00:00.000Z")

    @Before
    fun setUp() {
        ClipboardPushBus.unbind()
        clipboard = FakeClipboardAccess()
        outbound = mutableListOf()
        now = Instant.parse("2026-12-19T13:00:00.000Z")
        engine = ClipboardEngine(
            clipboard = clipboard,
            localDeviceId = phone,
            clock = { now },
        )
        engine.onOutbound = { outbound += it }
    }

    @After
    fun tearDown() {
        ClipboardPushBus.unbind()
    }

    @Test
    fun itemCountZeroDoesNotReadItemZeroOrEmit() {
        clipboard.itemCount = 0
        clipboard.text = "should-not-be-read"
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(0, clipboard.itemZeroReads)
        assertTrue(outbound.isEmpty())
        assertNull(engine.currentStamp)
    }

    @Test
    fun clipboardTextCoerceGuardsZeroItemCount() {
        var called = false
        val text = ClipboardText.coercePrimaryText(0) {
            called = true
            "nope"
        }
        assertNull(text)
        assertFalse(called)
        assertEquals(
            "hello",
            ClipboardText.coercePrimaryText(1) { "hello" },
        )
    }

    @Test
    fun autoWatchCapturedTextIsAcceptedWhenBackgroundClipboardIsEmpty() {
        clipboard.itemCount = 0
        clipboard.text = null
        val accepted = engine.tryAcceptCapturedText(
            text = "from-shizuku",
            reason = ClipboardPushReason.AUTO_WATCH,
        )
        assertTrue(accepted)
        assertEquals(1, outbound.size)
        assertEquals("from-shizuku", outbound.single().update.text)
        assertEquals(ClipboardPushReason.AUTO_WATCH, outbound.single().reason)
    }

    @Test
    fun autoWatchHonorsSensitiveFilterAndRemoteEcho() {
        clipboard.itemCount = 0
        assertFalse(
            engine.tryAcceptCapturedText(
                text = "secret",
                reason = ClipboardPushReason.AUTO_WATCH,
                sensitive = true,
            )
        )
        engine.syncSensitive = true
        assertTrue(
            engine.tryAcceptCapturedText(
                text = "secret",
                reason = ClipboardPushReason.AUTO_WATCH,
                sensitive = true,
            )
        )

        engine.write(dev.macroid.protocol.ClipboardDigest.snapshot("from-mac"))
        outbound.clear()
        assertFalse(
            engine.tryAcceptCapturedText(
                text = "from-mac",
                reason = ClipboardPushReason.AUTO_WATCH,
            )
        )
        assertTrue(outbound.isEmpty())
    }

    @Test
    fun sensitiveFlagSkipsLocalPushCompletely() {
        clipboard.itemCount = 1
        clipboard.text = "secret"
        clipboard.sensitive = true
        engine.requestPush(ClipboardPushReason.QUICK_SETTINGS_TILE)
        engine.requestPush(ClipboardPushReason.NOTIFICATION_ACTION)
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertTrue(outbound.isEmpty())
        assertNull(engine.lastObservedHash)
    }

    @Test
    fun sensitiveDetectorHonorsApi33AndFallbackKey() {
        assertFalse(
            SensitiveClipDetector.isSensitive(
                sdkInt = 32,
                extraIsSensitive = true,
                fallbackIsSensitive = true,
            )
        )
        assertTrue(
            SensitiveClipDetector.isSensitive(
                sdkInt = 33,
                extraIsSensitive = true,
                fallbackIsSensitive = false,
            )
        )
        assertTrue(
            SensitiveClipDetector.isSensitive(
                sdkInt = 34,
                extraIsSensitive = false,
                fallbackIsSensitive = true,
            )
        )
        assertTrue(
            SensitiveClipDetector.isSensitive(
                sdkInt = 33,
                extras = mapOf(SensitiveClipDetector.EXTRA_IS_SENSITIVE to true),
            )
        )
        assertFalse(
            SensitiveClipDetector.isSensitive(
                sdkInt = 33,
                extras = mapOf(SensitiveClipDetector.EXTRA_IS_SENSITIVE to false),
            )
        )
    }

    @Test
    fun unchangedClipboardDoesNotRestampOnResume() {
        clipboard.setLocal("hello")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, outbound.size)
        val firstStamp = engine.currentStamp
        val firstTimestamp = firstStamp!!.timestamp

        now = Instant.parse("2026-12-19T13:05:00.000Z")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, outbound.size)
        assertEquals(firstTimestamp, engine.currentStamp!!.timestamp)
        assertEquals(firstStamp, engine.currentStamp)
    }

    @Test
    fun busPublishDoesNotRestampUnchangedFocusCapture() {
        ClipboardPushBus.bind(engine)
        val received = mutableListOf<String>()
        ClipboardPushBus.listener = { snapshot, _ -> received += snapshot.sha256 }

        val snapshot = ClipboardDigest.snapshot("hello")
        clipboard.setLocal("hello")
        ClipboardPushBus.publish(snapshot, ClipboardPushReason.APP_FOCUS)
        assertEquals(1, received.size)
        val stampedAt = engine.currentStamp!!.timestamp

        now = Instant.parse("2026-12-19T14:00:00.000Z")
        ClipboardPushBus.publish(snapshot, ClipboardPushReason.APP_FOCUS)
        assertEquals(1, received.size)
        assertEquals(stampedAt, engine.currentStamp!!.timestamp)
    }

    @Test
    fun malformedTimestampRejectionInClipboardLWW() {
        clipboard.setLocal("local")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        val writesBefore = clipboard.writes

        val ack = engine.applyInbound(
            messageId = messageId,
            timestamp = "not-a-timestamp",
            sourceDeviceId = mac,
            update = utf8("from-mac"),
        )

        assertEquals(ClipboardEngine.STATUS_REJECTED, ack.status)
        assertEquals(ClipboardEngine.REASON_INVALID_TIMESTAMP, ack.reason)
        assertEquals(writesBefore, clipboard.writes)
        assertEquals("local", clipboard.text)

        assertNull(ClipboardTimestamps.parseOrNull("yesterday"))
        assertNull(ClipboardTimestamps.parseOrNull(""))
        assertNull(
            ClipboardTimestamps.decideOrMalformed(
                ClipboardStamp("bogus", mac, ClipboardDigest.sha256("from-mac")),
                engine.currentStamp,
            )
        )

        // Protocol LWW must not crash clipboard apply even if parseTimestamp
        // still throws DateTimeParseException for malformed input.
        runCatching {
            ClipboardLWW.decide(
                ClipboardStamp("bogus", mac, ClipboardDigest.sha256("from-mac")),
                ClipboardStamp("2026-12-19T13:00:00.000Z", phone, ClipboardDigest.sha256("local")),
            )
        }
        val ackAfterLww = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440099",
            timestamp = "bogus",
            sourceDeviceId = mac,
            update = utf8("from-mac"),
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, ackAfterLww.status)
        assertEquals(ClipboardEngine.REASON_INVALID_TIMESTAMP, ackAfterLww.reason)
    }

    @Test
    fun lwwTieBreakUsesLexicographicDeviceId() {
        clipboard.setLocal("phone-copy")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        val stamp = engine.currentStamp!!
        assertEquals(phone, stamp.sourceDeviceId)

        val macWins = engine.applyInbound(
            messageId = messageId,
            timestamp = stamp.timestamp,
            sourceDeviceId = mac,
            update = utf8("mac-copy"),
        )
        // mac "aaa…" < phone "bbb…", so the phone stamp wins and inbound is stale.
        assertEquals(ClipboardEngine.STATUS_REJECTED, macWins.status)
        assertEquals(ClipboardEngine.REASON_STALE, macWins.reason)
        assertEquals("phone-copy", clipboard.text)

        val laterPhone = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"
        val inbound = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440001",
            timestamp = stamp.timestamp,
            sourceDeviceId = laterPhone,
            update = utf8("later-id"),
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, inbound.status)
        assertEquals("later-id", clipboard.text)
        assertEquals(laterPhone, engine.currentStamp!!.sourceDeviceId)
    }

    @Test
    fun laterTimestampWinsAndOlderIsStale() {
        clipboard.setLocal("phone-copy")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)

        val applied = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:01.000Z",
            sourceDeviceId = mac,
            update = utf8("mac-copy"),
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, applied.status)
        assertEquals("mac-copy", clipboard.text)

        val stale = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440002",
            timestamp = "2026-12-19T12:59:59.000Z",
            sourceDeviceId = mac,
            update = utf8("older"),
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, stale.status)
        assertEquals(ClipboardEngine.REASON_STALE, stale.reason)
        assertEquals("mac-copy", clipboard.text)
    }

    @Test
    fun loopSuppressionDropsRemoteEchoAndAllowsRecopy() {
        val remote = utf8("hello")
        val ack = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:01.000Z",
            sourceDeviceId = mac,
            update = remote,
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, ack.status)
        assertEquals(remote.sha256, engine.lastRemoteAppliedHash)
        assertEquals(1, clipboard.writes)

        outbound.clear()
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        engine.requestPush(ClipboardPushReason.AUTO_WATCH)
        assertTrue(outbound.isEmpty())

        clipboard.setLocal("world")
        now = Instant.parse("2026-12-19T13:00:02.000Z")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, outbound.size)
        assertEquals("world", outbound.single().update.text)
        assertNull(engine.lastRemoteAppliedHash)

        clipboard.setLocal("hello")
        now = Instant.parse("2026-12-19T13:00:03.000Z")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(2, outbound.size)
        assertEquals("hello", outbound.last().update.text)
    }

    @Test
    fun writeVerifiesDigestAndUpdatesLoopGuard() {
        val good = ClipboardDigest.snapshot("hello")
        engine.write(good)
        assertEquals("hello", clipboard.text)
        assertEquals(good.sha256, engine.lastRemoteAppliedHash)

        val bad = ClipboardSnapshot(text = "hello", sha256 = "a".repeat(64), byteLength = 5)
        engine.write(bad)
        assertEquals("hello", clipboard.text)
        assertEquals(1, clipboard.writes)
    }

    @Test
    fun inboundHashMismatchIsRejectedWithoutWrite() {
        val ack = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:01.000Z",
            sourceDeviceId = mac,
            update = ClipboardUpdate(
                text = "hello",
                sha256 = "a".repeat(64),
                byteLength = 5,
            ),
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, ack.status)
        assertEquals(ClipboardEngine.REASON_HASH_MISMATCH, ack.reason)
        assertEquals(0, clipboard.writes)
    }

    @Test
    fun oneMebibyteLimitRejectsOversizedInboundAndOutbound() {
        val allowed = "a".repeat(MAX_CLIPBOARD_BYTES)
        val tooLarge = "a".repeat(MAX_CLIPBOARD_BYTES + 1)
        assertEquals(1_048_576, MAX_CLIPBOARD_BYTES)

        clipboard.setLocal(tooLarge)
        engine.requestPush(ClipboardPushReason.SHARE_SHEET)
        assertTrue(outbound.isEmpty())

        val rejected = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:01.000Z",
            sourceDeviceId = mac,
            update = utf8(tooLarge),
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, rejected.status)
        assertEquals(ClipboardEngine.REASON_TOO_LARGE, rejected.reason)
        assertEquals(0, clipboard.writes)

        val applied = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440003",
            timestamp = "2026-12-19T13:00:02.000Z",
            sourceDeviceId = mac,
            update = utf8(allowed),
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, applied.status)
        assertEquals(MAX_CLIPBOARD_BYTES, clipboard.text!!.toByteArray(Charsets.UTF_8).size)
    }

    @Test
    fun inboundSensitiveIsBlockedUnlessOptedIn() {
        val update = utf8("secret").copy(sensitive = true)
        val blocked = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:01.000Z",
            sourceDeviceId = mac,
            update = update,
        )
        assertEquals(ClipboardEngine.STATUS_REJECTED, blocked.status)
        assertEquals(ClipboardEngine.REASON_SENSITIVE_BLOCKED, blocked.reason)

        engine.syncSensitive = true
        val applied = engine.applyInbound(
            messageId = "550e8400-e29b-41d4-a716-446655440004",
            timestamp = "2026-12-19T13:00:02.000Z",
            sourceDeviceId = mac,
            update = update,
        )
        assertEquals(ClipboardEngine.STATUS_APPLIED, applied.status)
        assertTrue(clipboard.sensitive)
    }

    @Test
    fun sensitiveLocalPushIsEmittedWhenOptedInAndKeepsLwwStamp() {
        engine.syncSensitive = true
        clipboard.itemCount = 1
        clipboard.text = "secret"
        clipboard.sensitive = true
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, outbound.size)
        assertEquals(true, outbound.single().update.sensitive)
        assertEquals(engine.currentStamp, outbound.single().stamp)
        assertEquals(engine.currentStamp, engine.lastOutbound!!.stamp)
        assertEquals(engine.currentStamp!!.timestamp, engine.lastOutbound!!.stamp.timestamp)

        val reply = engine.snapshotForRequest()
        assertEquals(true, reply!!.update.sensitive)
        assertEquals(engine.currentStamp!!.timestamp, reply.stamp.timestamp)
    }

    @Test
    fun duplicateHashAcksDuplicateWithoutRewrite() {
        clipboard.setLocal("hello")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        val writes = clipboard.writes
        val ack = engine.applyInbound(
            messageId = messageId,
            timestamp = "2026-12-19T13:00:09.000Z",
            sourceDeviceId = mac,
            update = utf8("hello"),
        )
        assertEquals(ClipboardEngine.STATUS_DUPLICATE, ack.status)
        assertEquals(writes, clipboard.writes)
    }

    @Test
    fun pushTriggerReasonsShareTheSameGuards() {
        clipboard.setLocal("tile-text")
        val trigger: ClipboardPushTrigger = engine
        trigger.requestPush(ClipboardPushReason.QUICK_SETTINGS_TILE)
        assertEquals(1, outbound.size)
        trigger.requestPush(ClipboardPushReason.NOTIFICATION_ACTION)
        trigger.requestPush(ClipboardPushReason.SHARE_SHEET)
        trigger.requestPush(ClipboardPushReason.APP_FOCUS)
        assertEquals(1, outbound.size)
        assertNotEquals(0, outbound.single().update.byteLength)
    }

    @Test
    fun requestSnapshotKeepsOriginalCopyTimestamp() {
        clipboard.setLocal("hello")
        engine.requestPush(ClipboardPushReason.APP_FOCUS)
        val original = engine.currentStamp!!.timestamp
        now = Instant.parse("2026-12-19T18:00:00.000Z")
        val reply = engine.snapshotForRequest()
        assertEquals(original, reply!!.stamp.timestamp)
        assertEquals("hello", reply.update.text)
    }

    private fun utf8(text: String): ClipboardUpdate {
        val snapshot = ClipboardDigest.snapshot(text)
        return ClipboardUpdate(
            text = text,
            sha256 = snapshot.sha256,
            byteLength = snapshot.byteLength,
        )
    }
}
