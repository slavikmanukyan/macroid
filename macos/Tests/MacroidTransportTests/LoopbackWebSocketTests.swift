import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class LoopbackWebSocketTests: XCTestCase {
    private var server: MacroidServer!

    override func tearDown() async throws {
        try await server?.stop()
        server = nil
        try await super.tearDown()
    }

    func testWebSocketRejectsMissingAndQueryTokens() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()

        let missing = RawLoopbackClient(port: server.boundPort)
        try await missing.start()
        let missingStatus = try await missing.upgrade(path: MacroidConstants.wsPath, headers: [:])
        XCTAssertEqual(missingStatus, 401)
        missing.cancel()

        let query = RawLoopbackClient(port: server.boundPort)
        try await query.start()
        let queryStatus = try await query.upgrade(
            path: "\(MacroidConstants.wsPath)?access_token=\(token.raw)",
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(queryStatus, 401)
        query.cancel()

        let bogus = RawLoopbackClient(port: server.boundPort)
        try await bogus.start()
        let bogusStatus = try await bogus.upgrade(
            path: MacroidConstants.wsPath,
            headers: ["Authorization": "Bearer macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"]
        )
        XCTAssertEqual(bogusStatus, 401)
        bogus.cancel()
    }

    func testWebSocketAcceptsBearerAndClipboardRoundTrip() async throws {
        server = try TestSupport.makeServer()
        await server.router.register(AckingClipboardHandler(server: server))
        try await server.start()
        let token = try await pairPhone()

        let client = ProtocolWebSocketClient(port: server.boundPort, token: token)
        try await client.start()

        let hostHello = try await client.receive()
        XCTAssertEqual(hostHello.type, .deviceHello)
        XCTAssertEqual(hostHello.sourceDeviceId, TestSupport.hostId)

        let hello = DeviceHello(
            deviceId: TestSupport.phoneId,
            deviceName: "My Phone",
            platform: .android,
            appVersion: "0.1.0",
            capabilities: DeviceHello.v1Capabilities
        )
        try await client.send(
            AnyEnvelope(
                type: .deviceHello,
                sourceDeviceId: TestSupport.phoneId,
                payload: try encodePayload(hello)
            )
        )

        let update = try ClipboardUpdate.utf8Text("hello")
        let updateEnvelope = AnyEnvelope(
            type: .clipboardUpdate,
            sourceDeviceId: TestSupport.phoneId,
            payload: try encodePayload(update)
        )
        try await client.send(updateEnvelope)

        let ackEnvelope = try await withTimeout(seconds: 5) {
            while true {
                let envelope = try await client.receive()
                if envelope.type == .clipboardAck {
                    return envelope
                }
            }
        }
        let ack = try decodePayload(ClipboardAck.self, from: ackEnvelope.payload)
        XCTAssertEqual(ack.messageId, updateEnvelope.id)
        XCTAssertEqual(ack.status, .applied)
        client.cancel()
    }

    func testUnknownTypeDoesNotCloseSocket() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()

        let client = RawLoopbackClient(port: server.boundPort)
        try await client.start()
        let status = try await client.upgrade(
            path: MacroidConstants.wsPath,
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(status, 101)

        let hostHello = try await client.readTextEnvelope()
        XCTAssertEqual(hostHello.type, .deviceHello)

        let hello = DeviceHello(
            deviceId: TestSupport.phoneId,
            deviceName: "My Phone",
            platform: .android,
            appVersion: "0.1.0",
            capabilities: DeviceHello.v1Capabilities
        )
        try await client.sendText(
            String(decoding: try MacroidJSON.encode(
                AnyEnvelope(
                    type: .deviceHello,
                    sourceDeviceId: TestSupport.phoneId,
                    payload: try encodePayload(hello)
                )
            ), as: UTF8.self)
        )

        let unknown = AnyEnvelope(
            type: .custom("notification.post"),
            sourceDeviceId: TestSupport.phoneId,
            payload: .object(["title": .string("ignored")])
        )
        try await client.sendText(String(decoding: try MacroidJSON.encode(unknown), as: UTF8.self))

        let ping = AnyEnvelope(
            type: .ping,
            sourceDeviceId: TestSupport.phoneId,
            payload: try encodePayload(Heartbeat())
        )
        try await client.sendText(String(decoding: try MacroidJSON.encode(ping), as: UTF8.self))
        let pong = try await withTimeout(seconds: 5) {
            while true {
                let envelope = try await client.readTextEnvelope()
                if envelope.type == .pong {
                    return envelope
                }
            }
        }
        XCTAssertEqual(pong.type, .pong)
        client.cancel()
    }

    func testOversizedFrameCloses4420() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()

        let client = RawLoopbackClient(port: server.boundPort)
        try await client.start()
        let status = try await client.upgrade(
            path: MacroidConstants.wsPath,
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(status, 101)
        _ = try await client.readTextEnvelope()

        try await client.sendOversizedHeader(length: MacroidConstants.maxFrameBytes + 1)
        let code = try await withTimeout(seconds: 5) {
            try await client.readCloseCode()
        }
        XCTAssertEqual(code, 4420)
        client.cancel()
    }

    private func pairPhone() async throws -> DeviceToken {
        let qr = try await server.beginPairing()
        let (status, response) = try await TestSupport.pair(server: server, code: qr.pairingCode)
        XCTAssertEqual(status, 200)
        return DeviceToken(response!.deviceToken)
    }
}

private func withTimeout<T: Sendable>(
    seconds: TimeInterval,
    operation: @escaping @Sendable () async throws -> T
) async throws -> T {
    try await withThrowingTaskGroup(of: T.self) { group in
        group.addTask { try await operation() }
        group.addTask {
            try await Task.sleep(nanoseconds: UInt64(seconds * 1_000_000_000))
            throw NSError(domain: "test", code: 1, userInfo: [NSLocalizedDescriptionKey: "timed out"])
        }
        let value = try await group.next()!
        group.cancelAll()
        return value
    }
}
