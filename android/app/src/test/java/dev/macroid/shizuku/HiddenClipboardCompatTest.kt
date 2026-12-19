package dev.macroid.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HiddenClipboardCompatTest {
    @Test
    fun android14PlusPrefersAttributionAndDeviceId() {
        val sets = HiddenClipboardCompat.listenerArgumentSets(sdkInt = 34)
        assertEquals(listOf("com.android.shell", null, 0, 0), sets.first())
        assertTrue(sets.any { it == listOf("com.android.shell", 0) })
    }

    @Test
    fun android13PrefersCallingPackageAndUserId() {
        val sets = HiddenClipboardCompat.listenerArgumentSets(sdkInt = 33)
        assertEquals(listOf("com.android.shell", 0), sets.first())
        assertTrue(sets.any { it.size == 4 })
    }

    @Test
    fun samsungMixedOverloadsRemainInTheFallbackList() {
        val sets = HiddenClipboardCompat.listenerArgumentSets(sdkInt = 35)
        assertTrue(sets.any { it == listOf("com.android.shell", null, 0) })
        assertTrue(sets.any { it == listOf("com.android.shell") })
        assertTrue(sets.any { it.isEmpty() })
    }

    @Test
    fun arityMatchesListenerAndClipReads() {
        assertTrue(HiddenClipboardCompat.matchesArity(5, extraArgumentCount = 4, hasListener = true))
        assertTrue(HiddenClipboardCompat.matchesArity(4, extraArgumentCount = 4, hasListener = false))
        assertTrue(HiddenClipboardCompat.matchesArity(2, extraArgumentCount = 2, hasListener = false))
    }
}
