package dev.macroid.actions

import dev.macroid.R
import dev.macroid.i18n.StringResolver
import dev.macroid.protocol.ActionResult
import dev.macroid.protocol.QuickActions

object QuickActionFeedback {
    fun disconnected(strings: StringResolver): String =
        strings.get(R.string.feedback_mac_disconnected)

    fun sending(strings: StringResolver, action: String): String =
        strings.get(R.string.feedback_action_sending, label(strings, action))

    fun fromResult(strings: StringResolver, result: ActionResult): String {
        val name = label(strings, result.action)
        return when (result.status) {
            ActionResult.OK -> strings.get(R.string.feedback_action_ok, name)
            ActionResult.DENIED -> strings.get(R.string.feedback_action_denied, name)
            ActionResult.UNSUPPORTED -> strings.get(R.string.feedback_action_unsupported, name)
            ActionResult.INVALID_ARGUMENT -> strings.get(R.string.feedback_action_invalid, name)
            ActionResult.FAILED -> strings.get(R.string.feedback_action_failed, name)
            else -> strings.get(R.string.feedback_action_status, name, result.status)
        }
    }

    fun localReject(strings: StringResolver, action: String, reason: String): String = when (reason) {
        "unknown_action" -> strings.get(R.string.feedback_action_unknown, label(strings, action))
        "invalid_url" -> strings.get(R.string.feedback_action_invalid_url)
        "capability" -> strings.get(R.string.feedback_action_no_capability)
        else -> strings.get(R.string.feedback_action_unsent, label(strings, action))
    }

    fun label(strings: StringResolver, action: String): String = when (action) {
        QuickActions.LOCK_MAC -> strings.get(R.string.action_lock_mac)
        QuickActions.PAUSE_MEDIA -> strings.get(R.string.action_pause_media)
        QuickActions.OPEN_URL -> strings.get(R.string.action_open_url_short)
        QuickActions.TOGGLE_MUTE -> strings.get(R.string.action_toggle_mute)
        else -> action
    }
}
