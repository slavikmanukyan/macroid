package dev.macroid.actions

import dev.macroid.i18n.XmlStringCatalog
import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.QuickActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickActionFeedbackTest {
    private val strings = XmlStringCatalog.resolver()

    @Test
    fun resolvesDisconnectedAndSendingCopy() {
        assertEquals("Mac is disconnected", QuickActionFeedback.disconnected(strings))
        assertEquals("Sending Lock Mac…", QuickActionFeedback.sending(strings, QuickActions.LOCK_MAC))
        assertEquals("Sending Open URL…", QuickActionFeedback.sending(strings, QuickActions.OPEN_URL))
    }

    @Test
    fun resolvesResultStatusesFromStringCatalog() {
        assertEquals(
            "Toggle Mute succeeded",
            QuickActionFeedback.fromResult(
                strings,
                ActionResult(messageId = "1", action = QuickActions.TOGGLE_MUTE, status = ActionResult.OK)
            )
        )
        val denied = QuickActionFeedback.fromResult(
            strings,
            ActionResult(messageId = "1", action = QuickActions.PAUSE_MEDIA, status = ActionResult.DENIED)
        )
        assertTrue(denied.contains("denied on Mac"))
        assertEquals(
            "Lock Mac is not supported",
            QuickActionFeedback.fromResult(
                strings,
                ActionResult(messageId = "1", action = QuickActions.LOCK_MAC, status = ActionResult.UNSUPPORTED)
            )
        )
        assertEquals(
            "Open URL rejected: invalid argument",
            QuickActionFeedback.fromResult(
                strings,
                ActionResult(messageId = "1", action = QuickActions.OPEN_URL, status = ActionResult.INVALID_ARGUMENT)
            )
        )
        assertEquals(
            "Pause Media failed on the Mac",
            QuickActionFeedback.fromResult(
                strings,
                ActionResult(messageId = "1", action = QuickActions.PAUSE_MEDIA, status = ActionResult.FAILED)
            )
        )
        assertEquals(
            "Lock Mac finished with status busy",
            QuickActionFeedback.fromResult(
                strings,
                ActionResult(messageId = "1", action = QuickActions.LOCK_MAC, status = "busy")
            )
        )
    }

    @Test
    fun resolvesLocalRejectReasons() {
        assertEquals(
            "run_shell is not a supported quick action",
            QuickActionFeedback.localReject(strings, "run_shell", "unknown_action")
        )
        assertEquals(
            "Open URL rejected: only http:// and https:// links are allowed",
            QuickActionFeedback.localReject(strings, QuickActions.OPEN_URL, "invalid_url")
        )
        assertEquals(
            "The paired Mac does not advertise quick actions",
            QuickActionFeedback.localReject(strings, QuickActions.LOCK_MAC, "capability")
        )
        assertEquals(
            "Lock Mac could not be sent",
            QuickActionFeedback.localReject(strings, QuickActions.LOCK_MAC, "other")
        )
    }
}
