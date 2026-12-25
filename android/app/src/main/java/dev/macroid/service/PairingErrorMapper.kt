package dev.macroid.service

import dev.macroid.transport.TransportException
import dev.macroid.ui.PairingError

/**
 * Maps pairing transport failures to user-facing [PairingError] states.
 *
 * Matches typed [TransportException] subclasses first so generic substrings in
 * error messages (for example "generate" containing "rate") cannot misclassify
 * an expired/invalid code as a rate-limit lockout.
 */
object PairingErrorMapper {
    fun map(error: Throwable): PairingError = when (error) {
        is TransportException.PairingRateLimited -> PairingError.RATE_LIMITED
        is TransportException.PairingInvalidCode -> PairingError.EXPIRED_CODE
        is TransportException.AlreadyPaired -> PairingError.ALREADY_PAIRED
        is TransportException.NotOnTailnet -> PairingError.NOT_ON_TAILNET
        is TransportException.CleartextNotAllowed -> PairingError.MAGICDNS_REQUIRED
        is TransportException.NotTailscaleHost -> PairingError.INVALID_HOST
        is TransportException.PairingInvalidPayload -> PairingError.INVALID_PAYLOAD
        is TransportException.HttpFailure -> when (error.statusCode) {
            429 -> PairingError.RATE_LIMITED
            401 -> PairingError.EXPIRED_CODE
            403 -> PairingError.NOT_ON_TAILNET
            409 -> PairingError.ALREADY_PAIRED
            400 -> PairingError.INVALID_PAYLOAD
            else -> PairingError.UNREACHABLE
        }
        else -> mapFallbackMessage(error.message)
    }

    private fun mapFallbackMessage(raw: String?): PairingError {
        val message = (raw ?: "").lowercase()
        return when {
            "429" in message ||
                "pairing_rate_limited" in message ||
                "rate-limited" in message ||
                "rate limited" in message -> PairingError.RATE_LIMITED
            "409" in message ||
                "already_paired" in message ||
                "already paired" in message -> PairingError.ALREADY_PAIRED
            "403" in message || "not_on_tailnet" in message -> PairingError.NOT_ON_TAILNET
            "401" in message ||
                "expired" in message ||
                "invalid_pairing_code" in message -> PairingError.EXPIRED_CODE
            else -> PairingError.UNREACHABLE
        }
    }
}
