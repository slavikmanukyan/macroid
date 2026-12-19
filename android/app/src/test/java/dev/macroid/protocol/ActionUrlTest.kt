package dev.macroid.protocol

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionUrlTest {
    @Test
    fun allowsHttpAndHttps() {
        assertTrue(ActionUrl.isAllowed("https://example.com/docs"))
        assertTrue(ActionUrl.isAllowed("http://example.com"))
    }

    @Test
    fun rejectsDisallowedSchemes() {
        assertFalse(ActionUrl.isAllowed("file:///tmp/notes.txt"))
        assertFalse(ActionUrl.isAllowed("javascript:alert(1)"))
        assertFalse(ActionUrl.isAllowed("ssh://example.com"))
        assertFalse(ActionUrl.isAllowed("macroid://pair"))
        assertFalse(ActionUrl.isAllowed("ftp://example.com"))
    }

    @Test
    fun rejectsUnknownCatalogNames() {
        assertFalse(QuickActions.isCatalogAction("run_shell"))
        assertTrue(QuickActions.isCatalogAction(QuickActions.LOCK_MAC))
    }
}
