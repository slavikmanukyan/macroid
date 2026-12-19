package dev.macroid.discovery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class PairingQrParserTest {
    private val parser = PairingQrParser()

    @Test
    fun parsesMagicDnsUri() {
        val payload = parser.parse(
            "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917" +
                "&deviceId=11111111-1111-4111-8111-111111111111&name=My%20Mac"
        )
        assertEquals("my-mac.tailnet.ts.net", payload.host)
        assertEquals(17490, payload.port)
        assertEquals("482917", payload.pairingCode)
        assertEquals("My Mac", payload.name)
        assertEquals("11111111-1111-4111-8111-111111111111", payload.deviceId)
        assertFalse(payload.requiresTls)
        assertFalse(payload.tls)
    }

    @Test
    fun trimsTrailingDotMagicDnsFromUri() {
        val payload = parser.parse(
            "macroid://pair?host=my-mac.tailnet.ts.net.&port=17490&code=000042"
        )
        assertEquals("my-mac.tailnet.ts.net", payload.host)
        assertEquals("000042", payload.pairingCode)
        assertFalse(payload.requiresTls)
    }

    @Test
    fun parsesCgnatAndIpv6AndFlagsTls() {
        val cgnat = parser.parse("macroid://pair?host=100.64.0.10&port=17490&code=482917")
        assertEquals("100.64.0.10", cgnat.host)
        assertTrue(cgnat.requiresTls)

        val ipv6 = parser.parse(
            "macroid://pair?host=${encode("[fd7a:115c:a1e0::10]")}&port=17490&code=482917&tls=true"
        )
        assertEquals("fd7a:115c:a1e0::10", ipv6.host)
        assertTrue(ipv6.tls)
        assertTrue(ipv6.requiresTls)
    }

    @Test
    fun parsesProtocolJsonQr() {
        val payload = parser.parse(
            """
            {
              "version": 1,
              "host": "my-mac.tailnet.ts.net",
              "port": 17490,
              "pairingCode": "482917",
              "deviceId": "11111111-1111-4111-8111-111111111111",
              "expiresAt": "2026-12-19T13:05:00.000Z"
            }
            """.trimIndent()
        )
        assertEquals("my-mac.tailnet.ts.net", payload.host)
        assertEquals("482917", payload.pairingCode)
        assertEquals("2026-12-19T13:05:00.000Z", payload.expiresAt)
        val qr = MacroidQrParser().parse(
            """
            {"version":1,"host":"my-mac.tailnet.ts.net","port":17490,
             "pairingCode":"482917","deviceId":"11111111-1111-4111-8111-111111111111"}
            """.trimIndent()
        )
        assertEquals("my-mac.tailnet.ts.net", qr.host)
        assertEquals("482917", qr.pairingCode)
    }

    @Test
    fun defaultsPortWhenOmitted() {
        val payload = parser.parse("macroid://pair?host=my-mac.tailnet.ts.net&code=482917")
        assertEquals(17490, payload.port)
        assertNull(payload.deviceId)
    }

    @Test
    fun rejectsNonTailscaleAndMalformedHosts() {
        assertRejected("macroid://pair?host=192.168.1.10&port=17490&code=482917")
        assertRejected("macroid://pair?host=example.com&port=17490&code=482917")
        assertRejected("macroid://pair?host=100.63.0.10&port=17490&code=482917")
        assertRejected("macroid://pair?host=100.128.0.10&port=17490&code=482917")
        assertRejected("macroid://pair?host=100.64.0.999&port=17490&code=482917")
        assertRejected("macroid://pair?host=fd7a:115c:a1e0:&port=17490&code=482917")
        assertRejected("macroid://pair?host=fd7a:115c:a1e0:zzzz::1&port=17490&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net.example.com&port=17490&code=482917")
    }

    @Test
    fun rejectsInvalidPortsAndCodes() {
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=0&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=65536&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=17490abc&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=17490&code=48291")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=17490&code=4829177")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&port=17490&code=48291a")
    }

    @Test
    fun rejectsMaliciousOrForeignUris() {
        assertRejected("javascript:alert(1)")
        assertRejected("https://pair?host=my-mac.tailnet.ts.net&code=482917")
        assertRejected("macroid://evil?host=my-mac.tailnet.ts.net&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&code=482917&host=example.com")
        assertRejected("macroid://user@pair?host=my-mac.tailnet.ts.net&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net/../evil&code=482917")
        assertRejected("macroid://pair?host=my-mac.tailnet.ts.net&code=482917#fragment")
        assertRejected("""{"version":1,"host":"example.com","port":17490,"pairingCode":"482917"}""")
        assertRejected("""{"version":2,"host":"my-mac.tailnet.ts.net","port":17490,"pairingCode":"482917"}""")
        val nested = "{\"a\":".repeat(40) + "1" + "}".repeat(40)
        assertRejected(nested)
    }

    private fun assertRejected(raw: String) {
        try {
            parser.parse(raw)
            fail("expected rejection for $raw")
        } catch (_: DiscoveryException) {
            // expected
        }
    }

    private fun encode(value: String): String =
        java.net.URLEncoder.encode(value, Charsets.UTF_8)
}
