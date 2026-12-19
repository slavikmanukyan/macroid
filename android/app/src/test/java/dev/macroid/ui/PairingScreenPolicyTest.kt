package dev.macroid.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PairingScreenPolicyTest {
    @Test
    fun magicDnsDetailsAppearOnlyForMagicDnsRequired() {
        assertTrue(PairingScreenPolicy.showMagicDnsDetails(PairingError.MAGICDNS_REQUIRED))
        assertFalse(PairingScreenPolicy.showMagicDnsDetails(null))
        assertFalse(PairingScreenPolicy.showMagicDnsDetails(PairingError.INVALID_HOST))
        assertFalse(PairingScreenPolicy.showMagicDnsDetails(PairingError.UNREACHABLE))
    }

    @Test
    fun manualDetailsExpandForFieldValidationErrors() {
        assertTrue(PairingScreenPolicy.shouldExpandManualDetails(PairingError.INVALID_HOST))
        assertTrue(PairingScreenPolicy.shouldExpandManualDetails(PairingError.MAGICDNS_REQUIRED))
        assertTrue(PairingScreenPolicy.shouldExpandManualDetails(PairingError.INVALID_PORT))
        assertTrue(PairingScreenPolicy.shouldExpandManualDetails(PairingError.INVALID_CODE))
        assertFalse(PairingScreenPolicy.shouldExpandManualDetails(null))
        assertFalse(PairingScreenPolicy.shouldExpandManualDetails(PairingError.INVALID_QR))
    }

    @Test
    fun fillFromPasteRequiresNonBlankPayload() {
        assertFalse(PairingScreenPolicy.canFillFromPastedPayload(""))
        assertFalse(PairingScreenPolicy.canFillFromPastedPayload("   "))
        assertTrue(
            PairingScreenPolicy.canFillFromPastedPayload(
                "macroid://pair?host=my-mac.tailnet.ts.net&port=17490&code=482917"
            )
        )
    }
}
