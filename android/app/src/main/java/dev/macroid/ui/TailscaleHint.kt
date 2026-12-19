package dev.macroid.ui

import dev.macroid.service.ConnectionStatus

/**
 * Home-screen Tailscale copy. Shown only when the tailnet is down or the
 * paired Mac is unreachable; connected sessions stay quiet.
 */
object TailscaleHint {
    const val TAILSCALE_DOWN =
        "Tailscale does not look connected on this phone. Open Tailscale and confirm both devices are on the same tailnet."
    const val UNREACHABLE =
        "Tailscale is up, but MagicDNS did not resolve or the Mac did not answer. Confirm Macroid is running on the Mac."

    fun message(tailscaleUp: Boolean, status: ConnectionStatus): String {
        return when {
            !tailscaleUp -> TAILSCALE_DOWN
            status == ConnectionStatus.UNREACHABLE -> UNREACHABLE
            else -> ""
        }
    }

    fun isVisible(hint: String): Boolean = hint.isNotBlank()
}
