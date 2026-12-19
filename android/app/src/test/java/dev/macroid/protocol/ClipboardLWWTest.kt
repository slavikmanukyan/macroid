package dev.macroid.protocol

import org.junit.Assert.assertEquals
import org.junit.Test

class ClipboardLWWTest {
    private val mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"

    @Test
    fun laterTimestampWins() {
        val current = ClipboardStamp("2026-12-19T13:00:00.000Z", phone, ClipboardDigest.sha256("phone"))
        val incoming = ClipboardStamp("2026-12-19T13:00:01.000Z", mac, ClipboardDigest.sha256("mac"))
        assertEquals(ClipboardLwwDecision.APPLY, ClipboardLWW.decide(incoming, current))
        assertEquals(ClipboardLwwDecision.STALE, ClipboardLWW.decide(current, incoming))
    }

    @Test
    fun equalTimestampUsesLexicographicDeviceId() {
        val ts = "2026-12-19T13:00:00.000Z"
        val macStamp = ClipboardStamp(ts, mac, ClipboardDigest.sha256("mac"))
        val phoneStamp = ClipboardStamp(ts, phone, ClipboardDigest.sha256("phone"))
        assertEquals(ClipboardLwwDecision.APPLY, ClipboardLWW.decide(phoneStamp, macStamp))
        assertEquals(ClipboardLwwDecision.STALE, ClipboardLWW.decide(macStamp, phoneStamp))
    }

    @Test
    fun sameHashIsDuplicate() {
        val hash = ClipboardDigest.sha256("hello")
        val a = ClipboardStamp("2026-12-19T13:00:00.000Z", mac, hash)
        val b = ClipboardStamp("2026-12-19T13:00:01.000Z", phone, hash)
        assertEquals(ClipboardLwwDecision.DUPLICATE, ClipboardLWW.decide(b, a))
    }
}
