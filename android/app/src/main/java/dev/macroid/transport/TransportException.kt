package dev.macroid.transport

/**
 * Typed transport failures with user-facing messages. Never include a raw
 * [DeviceToken], pairing code, or clipboard body in [message].
 */
sealed class TransportException(
    message: String,
    cause: Throwable? = null
) : Exception(message, cause) {

    class CleartextNotAllowed(
        val host: String,
        val scheme: String
    ) : TransportException(cleartextMessage(host, scheme))

    class NotTailscaleHost(
        val host: String
    ) : TransportException(
        "Host '${host.ifBlank { "this host" }}' is not a Tailscale MagicDNS name, " +
            "CGNAT address, or Tailscale IPv6 ULA."
    )

    class HandlerFailed : TransportException(
        "A Macroid message handler failed while processing an inbound envelope."
    )

    class InvalidUrl(url: String) : TransportException(
        "Macroid could not parse the connection URL."
    ) {
        val redactedUrl: String = redactSecrets(url)
    }

    class QueryTokenForbidden : TransportException(
        "WebSocket upgrades must send Authorization: Bearer and must not put the device token in the URL."
    )

    class PairingInvalidCode : TransportException(
        "The pairing code is wrong or expired. Generate a new code on the Mac and try again."
    )

    class PairingRateLimited(
        val retryAfterSeconds: Int?
    ) : TransportException(rateLimitMessage(retryAfterSeconds))

    class PairingInvalidPayload : TransportException(
        "The pairing request was rejected as invalid."
    )

    class NotOnTailnet : TransportException(
        "The Mac refused the request because it did not arrive over Tailscale."
    )

    class AlreadyPaired : TransportException(
        "This phone is already paired. Unpair first, then try again."
    )

    class Unauthorized : TransportException(
        "The device token was rejected. Pair this phone with the Mac again."
    )

    class AuthRevoked : TransportException(
        "The Mac revoked this phone's pairing. Pair again to resume clipboard sync."
    )

    class FrameTooLarge(
        val byteCount: Int,
        val maxFrameBytes: Int
    ) : TransportException(
        "A WebSocket frame was $byteCount bytes, which exceeds the $maxFrameBytes-byte limit."
    )

    class ProtocolError(detail: String) : TransportException(
        "The peer sent a protocol error: $detail"
    )

    class HeartbeatTimeout : TransportException(
        "The Macroid connection timed out waiting for a heartbeat."
    )

    class NotConnected : TransportException(
        "Macroid is not connected to the Mac."
    )

    class HttpFailure(
        val statusCode: Int,
        val path: String
    ) : TransportException("HTTP $statusCode from $path")

    class ConnectionFailed(cause: Throwable? = null) : TransportException(
        "Could not reach the Mac over Tailscale.",
        cause
    )

    companion object {
        fun cleartextMessage(host: String, scheme: String): String {
            val safeHost = host.ifBlank { "this host" }
            return "Android requires MagicDNS (*.ts.net) for cleartext $scheme:// " +
                "connections. Host '$safeHost' cannot use $scheme://. " +
                "Use the Mac's MagicDNS name (for example my-mac.tailnet.ts.net) " +
                "or wss:// with a certificate from tailscale cert."
        }

        fun rateLimitMessage(retryAfterSeconds: Int?): String {
            return if (retryAfterSeconds != null && retryAfterSeconds > 0) {
                "Pairing is rate-limited. Try again in $retryAfterSeconds seconds."
            } else {
                "Pairing is rate-limited. Wait and try again."
            }
        }
    }
}

private val TOKEN_PATTERN = Regex("macroid_[A-Za-z0-9_-]+")
private val BEARER_PATTERN = Regex("Bearer\\s+\\S+", RegexOption.IGNORE_CASE)

/** Strip device tokens and Bearer credentials from log or error text. */
fun redactSecrets(text: String): String {
    return text
        .replace(BEARER_PATTERN, "Bearer ***")
        .replace(TOKEN_PATTERN, "macroid_***")
}
