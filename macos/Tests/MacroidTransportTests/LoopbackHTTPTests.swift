import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class LoopbackHTTPTests: XCTestCase {
    private var server: MacroidServer!

    override func tearDown() async throws {
        try await server?.stop()
        server = nil
        try await super.tearDown()
    }

    func testHealthReturnsDeviceMetadata() async throws {
        server = try TestSupport.makeServer()
        try await server.start()

        let (status, data) = try await TestSupport.http(
            port: server.boundPort,
            method: "GET",
            path: MacroidConstants.healthPath
        )
        XCTAssertEqual(status, 200)
        let health = try MacroidJSON.decode(HealthResponse.self, from: data)
        XCTAssertEqual(health.status, "ok")
        XCTAssertEqual(health.protocolVersion, 1)
        XCTAssertEqual(health.appVersion, "0.1.0")
        XCTAssertEqual(health.deviceId, TestSupport.hostId)
        XCTAssertNotNil(health.uptimeSeconds)
    }

    func testPairSuccessAndCodeInvalidation() async throws {
        server = try TestSupport.makeServer()
        try await server.start()

        let qr = try await server.beginPairing()
        let (okStatus, paired) = try await TestSupport.pair(server: server, code: qr.pairingCode)
        XCTAssertEqual(okStatus, 200)
        XCTAssertEqual(paired?.peerDeviceName, "My Mac")
        XCTAssertTrue(paired?.deviceToken.hasPrefix("macroid_") == true)
        XCTAssertEqual(paired?.wsUrl, "ws://my-mac.tailnet.ts.net:\(server.boundPort)/v1/ws")

        let (reuseStatus, _) = try await TestSupport.pair(
            server: server,
            code: qr.pairingCode,
            deviceId: LowercaseUUID(string: "cccccccc-cccc-4ccc-8ccc-cccccccccccc")!
        )
        XCTAssertEqual(reuseStatus, 401)
    }

    func testPairExpiry() async throws {
        let clock = ManualTransportClock()
        server = try TestSupport.makeServer(clock: clock)
        try await server.start()

        let expiring = try await server.beginPairing()
        clock.advance(by: MacroidConstants.pairingTTLSeconds + 1)
        let (expiredStatus, _) = try await TestSupport.pair(
            server: server,
            code: expiring.pairingCode,
            deviceId: LowercaseUUID(string: "dddddddd-dddd-4ddd-8ddd-dddddddddddd")!
        )
        XCTAssertEqual(expiredStatus, 401)
    }

    func testPairLockoutAfterFiveFailures() async throws {
        let clock = ManualTransportClock()
        server = try TestSupport.makeServer(clock: clock)
        try await server.start()

        var invalidatedCode: String?
        for index in 0..<MacroidConstants.pairingMaxAttempts {
            let fresh = try await server.beginPairing()
            if index == 0 {
                invalidatedCode = fresh.pairingCode
            }
            let wrong = fresh.pairingCode == "000000" ? "000001" : "000000"
            let (failStatus, _) = try await TestSupport.pair(
                server: server,
                code: wrong,
                deviceId: LowercaseUUID()
            )
            XCTAssertEqual(failStatus, 401, "attempt \(index) should be invalid")
        }

        let (staleStatus, _) = try await TestSupport.pair(
            server: server,
            code: invalidatedCode!,
            deviceId: LowercaseUUID()
        )
        XCTAssertEqual(staleStatus, 429)

        let locked = try await server.beginPairing()
        let (limitedStatus, limitedHeaders, limitedBody) = try await TestSupport.httpResponse(
            port: server.boundPort,
            method: "POST",
            path: MacroidConstants.pairPath,
            body: try MacroidJSON.encode(
                TestSupport.pairingRequest(code: locked.pairingCode, deviceId: LowercaseUUID())
            )
        )
        XCTAssertEqual(limitedStatus, 429)
        XCTAssertTrue(String(decoding: limitedBody, as: UTF8.self).contains("pairing_rate_limited"))
        let retryAfter = Int(limitedHeaders["retry-after"] ?? "")
        XCTAssertNotNil(retryAfter)
        XCTAssertGreaterThanOrEqual(retryAfter ?? 0, 1)
        XCTAssertLessThanOrEqual(retryAfter ?? 0, Int(MacroidConstants.pairingTTLSeconds))

        clock.advance(by: MacroidConstants.pairingTTLSeconds + 1)
        let recovered = try await server.beginPairing()
        let (recoveredStatus, recoveredPair) = try await TestSupport.pair(
            server: server,
            code: recovered.pairingCode,
            deviceId: LowercaseUUID(string: "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee")!
        )
        XCTAssertEqual(recoveredStatus, 200)
        XCTAssertNotNil(recoveredPair)
    }

    func testCapabilitiesRequireBearer() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let qr = try await server.beginPairing()
        let (_, paired) = try await TestSupport.pair(server: server, code: qr.pairingCode)
        let token = DeviceToken(paired!.deviceToken)

        let (unauthorized, _) = try await TestSupport.http(
            port: server.boundPort,
            method: "GET",
            path: MacroidConstants.capabilitiesPath
        )
        XCTAssertEqual(unauthorized, 401)

        let (ok, data) = try await TestSupport.http(
            port: server.boundPort,
            method: "GET",
            path: MacroidConstants.capabilitiesPath,
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(ok, 200)
        let hello = try MacroidJSON.decode(DeviceHello.self, from: data)
        XCTAssertTrue(hello.capabilities.contains("clipboard.text"))
        XCTAssertEqual(hello.deviceId, TestSupport.hostId)
    }

    func testIdleHTTPConnectionTimesOut() async throws {
        server = try TestSupport.makeServer(httpReadTimeout: 0.4)
        try await server.start()

        let client = RawLoopbackClient(port: server.boundPort)
        try await client.start()
        try await client.sendHTTP("GET /v1/health HTTP/1.1\r\nHost: 127.0.0.1\r\n")

        let closed = try await withTimeout(seconds: 3) {
            do {
                _ = try await client.readHTTPResponse()
                return false
            } catch {
                return true
            }
        }
        XCTAssertTrue(closed)
        client.cancel()
    }

    func testConcurrentConnectionLimitReturns503() async throws {
        server = try TestSupport.makeServer(httpReadTimeout: 5, maxConcurrentConnections: 1)
        try await server.start()

        let holder = RawLoopbackClient(port: server.boundPort)
        try await holder.start()
        try await holder.sendHTTP("GET /v1/health HTTP/1.1\r\nHost: 127.0.0.1\r\n")

        try await Task.sleep(nanoseconds: 150_000_000)
        let (status, body) = try await TestSupport.http(
            port: server.boundPort,
            method: "GET",
            path: MacroidConstants.healthPath
        )
        XCTAssertEqual(status, 503)
        XCTAssertTrue(String(decoding: body, as: UTF8.self).contains("too_many_connections"))
        holder.cancel()
    }
}
