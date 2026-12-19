package dev.macroid.ui

import dev.macroid.R
import dev.macroid.i18n.StringResolver
import dev.macroid.service.ConnectionStatus

/**
 * Home-screen Tailscale copy. Shown only when the tailnet is down or the
 * paired Mac is unreachable; connected sessions stay quiet.
 */
object TailscaleHint {
    fun message(strings: StringResolver, tailscaleUp: Boolean, status: ConnectionStatus): String {
        return when {
            !tailscaleUp -> strings.get(R.string.tailscale_hint_offline)
            status == ConnectionStatus.UNREACHABLE -> strings.get(R.string.tailscale_hint_unreachable)
            else -> ""
        }
    }

    fun isVisible(hint: String): Boolean = hint.isNotBlank()
}
