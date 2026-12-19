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

        let otherQuery = RawLoopbackClient(port: server.boundPort)
        try await otherQuery.start()
        let otherQueryStatus = try await otherQuery.upgrade(
            path: "\(MacroidConstants.wsPath)?foo=1",
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(otherQueryStatus, 401)
        otherQuery.cancel()

        let emptyQuery = RawLoopbackClient(port: server.boundPort)
        try await emptyQuery.start()
        let emptyQueryStatus = try await emptyQuery.upgrade(
            path: "\(MacroidConstants.wsPath)?",
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(emptyQueryStatus, 401)
        emptyQuery.cancel()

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

    func testSpoofedSourceDeviceIdCloses4401() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()
        let client = try await connectAndHello(token: token)

        let ping = AnyEnvelope(
            type: .ping,
            sourceDeviceId: TestSupport.hostId,
            payload: try encodePayload(Heartbeat())
        )
        try await client.sendText(String(decoding: try MacroidJSON.encode(ping), as: UTF8.self))
        let code = try await withTimeout(seconds: 5) {
            try await client.readCloseCode()
        }
        XCTAssertEqual(code, 4401)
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

    func testRevokeClosesActiveSessionWith4401() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()
        let client = try await connectAndHello(token: token)

        try await server.revoke(token: token)
        let code = try await withTimeout(seconds: 5) {
            try await client.readCloseCode()
        }
        XCTAssertEqual(code, 4401)
        client.cancel()
    }

    func testDeletePairClosesActiveSessionWith4401() async throws {
        server = try TestSupport.makeServer()
        try await server.start()
        let token = try await pairPhone()
        let client = try await connectAndHello(token: token)

        let (status, _) = try await TestSupport.http(
            port: server.boundPort,
            method: "DELETE",
            path: MacroidConstants.pairPath,
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(status, 204)
        let code = try await withTimeout(seconds: 5) {
            try await client.readCloseCode()
        }
        XCTAssertEqual(code, 4401)
        client.cancel()
    }

    func testReconnectCancelsReplacedSessionHelloTimer() async throws {
        server = try TestSupport.makeServer(helloTimeout: 0.4)
        try await server.start()
        let token = try await pairPhone()

        let first = RawLoopbackClient(port: server.boundPort)
        try await first.start()
        let firstStatus = try await first.upgrade(
            path: MacroidConstants.wsPath,
            headers: ["Authorization": token.authorizationHeader]
        )
        XCTAssertEqual(firstStatus, 101)
        _ = try await first.readTextEnvelope()

        let second = try await connectAndHello(token: token)
        try await Task.sleep(nanoseconds: 700_000_000)

        let ping = AnyEnvelope(
            type: .ping,
            sourceDeviceId: TestSupport.phoneId,
            payload: try encodePayload(Heartbeat())
        )
        try await second.sendText(String(decoding: try MacroidJSON.encode(ping), as: UTF8.self))
        let pong = try await withTimeout(seconds: 5) {
            while true {
                let envelope = try await second.readTextEnvelope()
                if envelope.type == .pong {
                    return envelope
                }
            }
        }
        XCTAssertEqual(pong.type, .pong)
        first.cancel()
        second.cancel()
    }

    private func pairPhone() async throws -> DeviceToken {
        let qr = try await server.beginPairing()
        let (status, response) = try await TestSupport.pair(server: server, code: qr.pairingCode)
        XCTAssertEqual(status, 200)
        return DeviceToken(response!.deviceToken)
    }

    private func connectAndHello(token: DeviceToken) async throws -> RawLoopbackClient {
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
        return client
    }
}
