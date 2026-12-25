package dev.macroid.service

import dev.macroid.transport.TransportException
import dev.macroid.ui.PairingError
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.IOException

class PairingErrorMapperTest {
    @Test
    fun invalidCodeMapsToExpiredCodeNotRateLimited() {
        // Regression: PairingInvalidCode's message contains the word "Generate",
        // which used to match substring `"rate" in message`.
        assertEquals(
            PairingError.EXPIRED_CODE,
            PairingErrorMapper.map(TransportException.PairingInvalidCode())
        )
    }

    @Test
    fun typedTransportExceptionsMapAccurately() {
        assertEquals(
            PairingError.RATE_LIMITED,
            PairingErrorMapper.map(TransportException.PairingRateLimited(retryAfterSeconds = 120))
        )
        assertEquals(
            PairingError.ALREADY_PAIRED,
            PairingErrorMapper.map(TransportException.AlreadyPaired())
        )
        assertEquals(
            PairingError.NOT_ON_TAILNET,
            PairingErrorMapper.map(TransportException.NotOnTailnet())
        )
        assertEquals(
            PairingError.MAGICDNS_REQUIRED,
            PairingErrorMapper.map(TransportException.CleartextNotAllowed("100.64.0.10", "http"))
        )
        assertEquals(
            PairingError.INVALID_HOST,
            PairingErrorMapper.map(TransportException.NotTailscaleHost("example.com"))
        )
        assertEquals(
            PairingError.INVALID_PAYLOAD,
            PairingErrorMapper.map(TransportException.PairingInvalidPayload())
        )
        assertEquals(
            PairingError.UNREACHABLE,
            PairingErrorMapper.map(TransportException.ConnectionFailed())
        )
    }

    @Test
    fun httpFailureStatusCodesMapAccurately() {
        assertEquals(PairingError.RATE_LIMITED, PairingErrorMapper.map(TransportException.HttpFailure(429, "/v1/pair")))
        assertEquals(PairingError.EXPIRED_CODE, PairingErrorMapper.map(TransportException.HttpFailure(401, "/v1/pair")))
        assertEquals(PairingError.NOT_ON_TAILNET, PairingErrorMapper.map(TransportException.HttpFailure(403, "/v1/pair")))
        assertEquals(PairingError.ALREADY_PAIRED, PairingErrorMapper.map(TransportException.HttpFailure(409, "/v1/pair")))
        assertEquals(PairingError.INVALID_PAYLOAD, PairingErrorMapper.map(TransportException.HttpFailure(400, "/v1/pair")))
        assertEquals(PairingError.UNREACHABLE, PairingErrorMapper.map(TransportException.HttpFailure(500, "/v1/pair")))
    }

    @Test
    fun fallbackMessageDoesNotMisclassifyWordsContainingRate() {
        assertEquals(
            PairingError.EXPIRED_CODE,
            PairingErrorMapper.map(IllegalStateException("Code expired. Generate a new code."))
        )
        assertEquals(
            PairingError.UNREACHABLE,
            PairingErrorMapper.map(IOException("Could not generate connection"))
        )
        assertEquals(
            PairingError.RATE_LIMITED,
            PairingErrorMapper.map(IOException("HTTP 429 pairing_rate_limited"))
        )
        assertEquals(
            PairingError.ALREADY_PAIRED,
            PairingErrorMapper.map(IOException("HTTP 409 already_paired"))
        )
    }
}
