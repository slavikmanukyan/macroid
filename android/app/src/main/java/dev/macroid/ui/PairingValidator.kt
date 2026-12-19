package dev.macroid.ui

import dev.macroid.protocol.TailscaleHosts

object PairingValidator {
    private val CODE = Regex("^[0-9]{6}$")

    fun validate(form: PairingFormState): PairingError? {
        val host = form.host.trim()
        if (host.isEmpty() || !TailscaleHosts.isTailscaleHost(host)) {
            return PairingError.INVALID_HOST
        }
        if (!form.useTls && !TailscaleHosts.androidCleartextAllowed(host)) {
            return PairingError.MAGICDNS_REQUIRED
        }
        val port = form.port.trim().toIntOrNull()
        if (port == null || port !in 1..65535) {
            return PairingError.INVALID_PORT
        }
        if (!form.pairingCode.trim().matches(CODE)) {
            return PairingError.INVALID_CODE
        }
        return null
    }
}
