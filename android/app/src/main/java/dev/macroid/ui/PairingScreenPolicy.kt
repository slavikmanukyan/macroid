package dev.macroid.ui

/**
 * Presentation rules for the paste-first pairing screen. Kept free of Compose
 * so JVM unit tests can cover expander and MagicDNS copy decisions.
 */
object PairingScreenPolicy {
    fun showMagicDnsDetails(error: PairingError?): Boolean =
        error == PairingError.MAGICDNS_REQUIRED

    fun shouldExpandManualDetails(error: PairingError?): Boolean = when (error) {
        PairingError.INVALID_HOST,
        PairingError.MAGICDNS_REQUIRED,
        PairingError.INVALID_PORT,
        PairingError.INVALID_CODE -> true
        else -> false
    }

    fun canFillFromPastedPayload(payload: String): Boolean = payload.isNotBlank()

    fun looksLikeMacroidPairingPayload(payload: String): Boolean {
        val trimmed = payload.trim()
        return trimmed.startsWith("macroid:", ignoreCase = true) || trimmed.startsWith("{")
    }

    fun shouldSubmitAfterScan(applied: Boolean): Boolean = applied
}
