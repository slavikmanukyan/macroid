package dev.macroid.transport

import dev.macroid.protocol.PairingRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class OkHttpPairingClientTest {
    private val pairingRequest = PairingRequest(
        pairingCode = "482917",
        deviceId = LOCAL_DEVICE_ID,
        deviceName = "My Phone",
        appVersion = "0.1.0"
    )

    @Test
    fun healthSucceedsOnMagicDns() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(
                200,
                """{"status":"ok","protocolVersion":1,"appVersion":"0.1.0","uptimeSeconds":42}"""
            )
        }.use { fixture ->
            val client = OkHttpPairingClient(InMemoryTokenStore(), fixture.httpClient)
            assertTrue(client.health(fixture.endpoint))
            assertEquals("/v1/health", fixture.requests.single().path)
            assertNull(fixture.requests.single().authorization)
        }
    }

    @Test
    fun pairStoresTokenAndNeverPutsItOnTheQueryString() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(
                200,
                """
                {
                  "deviceToken":"$FAKE_TOKEN",
                  "peerDeviceId":"$PEER_DEVICE_ID",
                  "peerDeviceName":"My Mac",
                  "protocolVersion":1,
                  "wsUrl":"ws://my-mac.tailnet.ts.net:17490/v1/ws"
                }
                """.trimIndent()
            )
        }.use { fixture ->
            val store = InMemoryTokenStore()
            val client = OkHttpPairingClient(store, fixture.httpClient)
            val response = client.pair(fixture.endpoint, pairingRequest)
            assertEquals(FAKE_TOKEN, response.deviceToken)
            assertEquals(FAKE_TOKEN, store.load()?.raw)
            assertEquals("DeviceToken(***)", store.load().toString())
            val recorded = fixture.requests.single()
            assertEquals("POST", recorded.method)
            assertEquals("/v1/pair", recorded.path)
            assertNull(recorded.query)
            assertTrue(recorded.body.contains("482917"))
        }
    }

    @Test
    fun pairInvalidCodeIs401() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(401, """{"code":"invalid_pairing_code"}""")
        }.use { fixture ->
            val store = InMemoryTokenStore()
            val client = OkHttpPairingClient(store, fixture.httpClient)
            try {
                client.pair(fixture.endpoint, pairingRequest)
                fail("expected PairingInvalidCode")
            } catch (error: TransportException.PairingInvalidCode) {
                assertTrue(error.message!!.contains("pairing code"))
                assertNull(store.load())
            }
        }
    }

    @Test
    fun pairRateLimitedUsesRetryAfter() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(
                429,
                """{"code":"pairing_rate_limited"}""",
                headers = mapOf("Retry-After" to "42")
            )
        }.use { fixture ->
            val client = OkHttpPairingClient(InMemoryTokenStore(), fixture.httpClient)
            try {
                client.pair(fixture.endpoint, pairingRequest)
                fail("expected PairingRateLimited")
            } catch (error: TransportException.PairingRateLimited) {
                assertEquals(42, error.retryAfterSeconds)
                assertTrue(error.message!!.contains("42"))
            }
        }
    }

    @Test
    fun capabilitiesSendsBearerHeaderOnly() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(
                200,
                """
                {
                  "deviceId":"$PEER_DEVICE_ID",
                  "deviceName":"My Mac",
                  "platform":"macos",
                  "appVersion":"0.1.0",
                  "protocolVersion":1,
                  "capabilities":["clipboard.request","clipboard.sensitive","clipboard.text"],
                  "limits":{"maxClipboardBytes":1048576}
                }
                """.trimIndent()
            )
        }.use { fixture ->
            val client = OkHttpPairingClient(InMemoryTokenStore(), fixture.httpClient)
            val hello = client.capabilities(fixture.endpoint, DeviceToken(FAKE_TOKEN))
            assertEquals("macos", hello.platform)
            val recorded = fixture.requests.single()
            assertEquals("/v1/capabilities", recorded.path)
            assertEquals("Bearer $FAKE_TOKEN", recorded.authorization)
            assertNull(recorded.query)
            assertFalse(recorded.path.contains("access_token"))
        }
    }

    @Test
    fun pairRejectsNonTailscaleWsUrl() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(
                200,
                """
                {
                  "deviceToken":"$FAKE_TOKEN",
                  "peerDeviceId":"$PEER_DEVICE_ID",
                  "peerDeviceName":"My Mac",
                  "protocolVersion":1,
                  "wsUrl":"wss://example.com:17490/v1/ws"
                }
                """.trimIndent()
            )
        }.use { fixture ->
            val store = InMemoryTokenStore()
            val client = OkHttpPairingClient(store, fixture.httpClient)
            try {
                client.pair(fixture.endpoint, pairingRequest)
                fail("expected NotTailscaleHost")
            } catch (error: TransportException.NotTailscaleHost) {
                assertEquals("example.com", error.host)
                assertNull(store.load())
            }
        }
    }

    @Test
    fun bearerRequestsDoNotFollowRedirects() = runBlocking {
        LocalHttpFixture { exchange ->
            if (exchange.path == "/v1/capabilities") {
                exchange.respond(
                    302,
                    "",
                    headers = mapOf("Location" to "http://my-mac.tailnet.ts.net:17490/v1/health")
                )
            } else {
                exchange.respond(200, """{"status":"ok","protocolVersion":1}""")
            }
        }.use { fixture ->
            val client = OkHttpPairingClient(InMemoryTokenStore(), fixture.httpClient)
            try {
                client.capabilities(fixture.endpoint, DeviceToken(FAKE_TOKEN))
                fail("expected redirect to be rejected")
            } catch (error: TransportException.HttpFailure) {
                assertEquals(302, error.statusCode)
            }
            assertEquals(1, fixture.requests.size)
            assertEquals("/v1/capabilities", fixture.requests.single().path)
            assertEquals("Bearer $FAKE_TOKEN", fixture.requests.single().authorization)
        }
    }

    @Test
    fun oversizedHttpResponseIsRejected() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(200, "x".repeat(OkHttpPairingClient.MAX_HTTP_RESPONSE_BYTES + 8))
        }.use { fixture ->
            val client = OkHttpPairingClient(InMemoryTokenStore(), fixture.httpClient)
            try {
                client.health(fixture.endpoint)
                fail("expected oversized body to fail")
            } catch (error: TransportException.ProtocolError) {
                assertTrue(error.message!!.contains("too large") || error.message!!.contains("invalid"))
            } catch (error: TransportException) {
                assertTrue(error.message!!.isNotBlank())
            }
        }
    }

    @Test
    fun unpairSendsBearerAndClearsStore() = runBlocking {
        LocalHttpFixture { exchange ->
            exchange.respond(204)
        }.use { fixture ->
            val store = InMemoryTokenStore()
            store.save(DeviceToken(FAKE_TOKEN))
            val client = OkHttpPairingClient(store, fixture.httpClient)
            client.unpair(fixture.endpoint, DeviceToken(FAKE_TOKEN))
            assertNull(store.load())
            val recorded = fixture.requests.single()
            assertEquals("DELETE", recorded.method)
            assertEquals("/v1/pair", recorded.path)
            assertEquals("Bearer $FAKE_TOKEN", recorded.authorization)
        }
    }
}
