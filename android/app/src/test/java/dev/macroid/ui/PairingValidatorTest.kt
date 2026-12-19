package dev.macroid.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PairingValidatorTest {
    @Test
    fun acceptsMagicDnsCleartextPairing() {
        val form = PairingFormState(
            host = "my-mac.tailnet.ts.net",
            port = "17490",
            pairingCode = "482917",
            useTls = false
        )
        assertNull(PairingValidator.validate(form))
    }

    @Test
    fun rejectsCgnatLiteralWithoutTls() {
        val form = PairingFormState(
            host = "100.64.0.10",
            port = "17490",
            pairingCode = "482917",
            useTls = false
        )
        assertEquals(PairingError.MAGICDNS_REQUIRED, PairingValidator.validate(form))
    }

    @Test
    fun acceptsCgnatLiteralWhenTlsEnabled() {
        val form = PairingFormState(
            host = "100.64.0.10",
            port = "17490",
            pairingCode = "000001",
            useTls = true
        )
        assertNull(PairingValidator.validate(form))
    }

    @Test
    fun rejectsLanHostAndShortCode() {
        assertEquals(
            PairingError.INVALID_HOST,
            PairingValidator.validate(PairingFormState(host = "mac.local", pairingCode = "482917"))
        )
        assertEquals(
            PairingError.INVALID_CODE,
            PairingValidator.validate(
                PairingFormState(host = "my-mac.tailnet.ts.net", pairingCode = "12345")
            )
        )
    }

    @Test
    fun rejectsOutOfRangePort() {
        val form = PairingFormState(
            host = "my-mac.tailnet.ts.net",
            port = "70000",
            pairingCode = "482917"
        )
        assertEquals(PairingError.INVALID_PORT, PairingValidator.validate(form))
    }
}
