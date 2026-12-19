package dev.macroid.actions

import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.QuickActions

object QuickActionFeedback {
    fun disconnected(): String = "Mac is disconnected"

    fun sending(action: String): String = "Sending ${label(action)}…"

    fun fromResult(result: ActionResult): String {
        val name = label(result.action)
        return when (result.status) {
            ActionResult.OK -> "$name succeeded"
            ActionResult.DENIED -> "$name denied on Mac. Allow it in Macroid Settings on the Mac."
            ActionResult.UNSUPPORTED -> "$name is not supported"
            ActionResult.INVALID_ARGUMENT -> "$name rejected: invalid argument"
            ActionResult.FAILED -> "$name failed on the Mac"
            else -> "$name finished with status ${result.status}"
        }
    }

    fun localReject(action: String, reason: String): String = when (reason) {
        "unknown_action" -> "${label(action)} is not a supported quick action"
        "invalid_url" -> "Open URL rejected: only http:// and https:// links are allowed"
        "capability" -> "The paired Mac does not advertise quick actions"
        else -> "${label(action)} could not be sent"
    }

    fun label(action: String): String = when (action) {
        QuickActions.LOCK_MAC -> "Lock Mac"
        QuickActions.PAUSE_MEDIA -> "Pause Media"
        QuickActions.OPEN_URL -> "Open URL"
        QuickActions.TOGGLE_MUTE -> "Toggle Mute"
        else -> action
    }
}
