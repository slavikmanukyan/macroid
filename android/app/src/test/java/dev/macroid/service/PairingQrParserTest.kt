package dev.macroid.service

import org.junit.Assert.assertEquals
import org.junit.Test

class PairingQrParserTest {
    private val parser = PairingQrParser()

    @Test
    fun parsesJsonQrPayload() {
        val qr = parser.parse(
            """
            {
              "version": 1,
              "host": "my-mac.tailnet.ts.net",
              "port": 17490,
              "pairingCode": "482917",
              "deviceId": "11111111-1111-4111-8111-111111111111"
            }
            """.trimIndent()
        )
        assertEquals("my-mac.tailnet.ts.net", qr.host)
        assertEquals("482917", qr.pairingCode)
        assertEquals(17490, qr.port)
    }

    @Test
    fun parsesMacroidPairUri() {
        val qr = parser.parse(
            "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
        )
        assertEquals("my-mac.tailnet.ts.net", qr.host)
        assertEquals("482917", qr.pairingCode)
    }

    @Test
    fun rejectsDeeplyNestedJsonQr() {
        val nested = "{\"a\":".repeat(40) + "1" + "}".repeat(40)
        try {
            parser.parse(nested)
            throw AssertionError("expected nested JSON to be rejected")
        } catch (_: IllegalArgumentException) {
            // expected
        }
    }
}
