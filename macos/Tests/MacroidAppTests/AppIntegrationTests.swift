import AppKit
import Foundation
import XCTest
@testable import MacroidApp
import MacroidClipboard
import MacroidProtocol
import MacroidTransport

@MainActor
final class AppIntegrationTests: XCTestCase {
    private var server: MacroidServer?
    private var pasteboard: NSPasteboard?
    private var controller: PasteboardController?

    override func tearDown() async throws {
        controller?.stop()
        try await server?.stop()
        pasteboard?.releaseGlobally()
        controller = nil
        pasteboard = nil
        server = nil
        try await super.tearDown()
    }

    func testPairingConnectInboundAckOutboundAndRevoke() async throws {
        let hostId = LowercaseUUID(string: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")!
        let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
        let settings = InMemorySettingsStore(deviceId: hostId)
        let pasteboard = NSPasteboard.withUniqueName()
        self.pasteboard = pasteboard
        pasteboard.clearContents()
        let controller = PasteboardController(
            pasteboard: pasteboard,
            localDeviceId: hostId.description,
            pollInterval: .milliseconds(20)
        )
        self.controller = controller

        let identity = HostIdentity(
            deviceId: hostId,
            deviceName: "My Mac",
            appVersion: "0.1.0"
        )
        let tokenStore = MacroidTransport.InMemoryTokenStore()
        let server = try MacroidServer(
            configuration: .loopbackForTesting(identity: identity),
            tokenStore: tokenStore
        )
        self.server = server

        let model = AppModel(
            discovery: OnlineDiscovery(),
            clipboard: controller,
            pairing: server,
            server: server,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: settings,
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: server,
            hostTokenStore: tokenStore,
            deviceName: "My Mac"
        )

        await model.start()
        XCTAssertEqual(model.deviceId, hostId)
        XCTAssertEqual(controller.localDeviceId, hostId.description)

        await model.beginPairing()
        let code = try XCTUnwrap(model.pairingSession?.code)
        XCTAssertEqual(code.count, 6)
        XCTAssertTrue(model.pairingSession?.uri.contains("name=") == true)

        let pairBody = try MacroidJSON.encode(
            PairingRequest(
                pairingCode: code,
                deviceId: phoneId,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0"
            )
        )
        let (pairStatus, pairData) = try await loopbackHTTP(
            port: server.boundPort,
            method: "POST",
            path: MacroidConstants.pairPath,
            body: pairBody
        )
        XCTAssertEqual(pairStatus, 200)
        let paired = try MacroidJSON.decode(PairingResponse.self, from: pairData)
        let token = DeviceToken(paired.deviceToken)

        let client = LoopbackPhoneClient(port: server.boundPort, token: token)
        try await client.connect()
        let hostHello = try await client.receive()
        XCTAssertEqual(hostHello.type, .deviceHello)
        XCTAssertEqual(hostHello.sourceDeviceId, hostId)

        try await client.send(
            AnyEnvelope(
                type: .deviceHello,
                sourceDeviceId: phoneId,
                payload: try encodeJSON(
                    DeviceHello(
                        deviceId: phoneId,
                        deviceName: "My Phone",
                        platform: .android,
                        appVersion: "0.1.0",
                        capabilities: DeviceHello.v1Capabilities
                    )
                )
            )
        )

        let update = try ClipboardUpdate.utf8Text("from-phone")
        let updateEnvelope = AnyEnvelope(
            type: .clipboardUpdate,
            sourceDeviceId: phoneId,
            payload: try encodeJSON(update)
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
        let ack = try decodeJSON(ClipboardAck.self, from: ackEnvelope.payload)
        XCTAssertEqual(ack.messageId, updateEnvelope.id)
        XCTAssertEqual(ack.status, .applied)
        XCTAssertEqual(pasteboard.string(forType: .string), "from-phone")
        XCTAssertEqual(controller.lastRemoteAppliedHash, update.sha256)

        pasteboard.clearContents()
        pasteboard.setString("from-mac", forType: .string)
        controller.poll()
        let outbound = try await withTimeout(seconds: 5) {
            while true {
                let envelope = try await client.receive()
                if envelope.type == .clipboardUpdate {
                    return envelope
                }
            }
        }
        let outboundUpdate = try decodeJSON(ClipboardUpdate.self, from: outbound.payload)
        XCTAssertEqual(outboundUpdate.text, "from-mac")
        XCTAssertEqual(outbound.sourceDeviceId, hostId)

        try await server.revoke(token: token)
        let closeCode = try await withTimeout(seconds: 5) {
            await client.waitUntilClosed()
        }
        XCTAssertEqual(closeCode, 4401)
        client.cancel()
    }

    func testExpiredPairingCodeIsKeptForRegenerateAndInvalidated() async throws {
        let hostId = LowercaseUUID(string: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")!
        let identity = HostIdentity(deviceId: hostId, deviceName: "My Mac")
        var configuration = TransportConfiguration.loopbackForTesting(identity: identity)
        configuration.pairingCodeTTL = 0.2
        let tokenStore = MacroidTransport.InMemoryTokenStore()
        let server = try MacroidServer(
            configuration: configuration,
            tokenStore: tokenStore
        )
        self.server = server

        let model = AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: server,
            server: server,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: InMemorySettingsStore(deviceId: hostId),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: server,
            hostTokenStore: tokenStore,
            deviceName: "My Mac"
        )
        await model.start()
        await model.beginPairing()
        let code = try XCTUnwrap(model.pairingSession?.code)

        try await Task.sleep(nanoseconds: 400_000_000)
        let expired = try XCTUnwrap(model.pairingSession)
        XCTAssertTrue(expired.isExpired())
        XCTAssertEqual(expired.code, code)
        XCTAssertEqual(model.lastActionMessage, "Pairing code expired. Generate a new one.")

        let pairBody = try MacroidJSON.encode(
            PairingRequest(
                pairingCode: code,
                deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0"
            )
        )
        let (status, _) = try await loopbackHTTP(
            port: server.boundPort,
            method: "POST",
            path: MacroidConstants.pairPath,
            body: pairBody
        )
        XCTAssertEqual(status, 401)
    }

    func testAlreadyPairedOverHTTPInvalidatesPairingSessionInAppModel() async throws {
        let hostId = LowercaseUUID(string: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")!
        let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
        let identity = HostIdentity(deviceId: hostId, deviceName: "My Mac")
        let configuration = TransportConfiguration.loopbackForTesting(identity: identity)
        let tokenStore = MacroidTransport.InMemoryTokenStore()
        try await tokenStore.save(
            PairedDevice(
                deviceId: phoneId,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0",
                token: "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
                pairedAt: Date()
            )
        )
        let server = try MacroidServer(
            configuration: configuration,
            tokenStore: tokenStore
        )
        self.server = server

        let model = AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: server,
            server: server,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: InMemorySettingsStore(deviceId: hostId),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: server,
            hostTokenStore: tokenStore,
            deviceName: "My Mac"
        )
        await model.start()
        await model.beginPairing()
        let code = try XCTUnwrap(model.pairingSession?.code)

        let pairBody = try MacroidJSON.encode(
            PairingRequest(
                pairingCode: code,
                deviceId: phoneId,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0"
            )
        )
        let (status, _) = try await loopbackHTTP(
            port: server.boundPort,
            method: "POST",
            path: MacroidConstants.pairPath,
            body: pairBody
        )
        XCTAssertEqual(status, 409)

        for _ in 0..<40 where !model.pairingSessionExpired {
            try await Task.sleep(nanoseconds: 25_000_000)
        }
        XCTAssertTrue(model.pairingSessionExpired)
        XCTAssertTrue(model.pairingNotice?.contains("already paired") == true)
    }
}

private func encodeJSON<T: Encodable>(_ value: T) throws -> JSONValue {
    let data = try MacroidJSON.encode(value)
    return try MacroidJSON.decode(JSONValue.self, from: data)
}

private func decodeJSON<T: Decodable>(_ type: T.Type, from payload: JSONValue) throws -> T {
    let data = try MacroidJSON.encode(payload)
    return try MacroidJSON.decode(type, from: data)
}

private func loopbackHTTP(
    port: Int,
    method: String,
    path: String,
    body: Data? = nil
) async throws -> (Int, Data) {
    var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)\(path)")!)
    request.httpMethod = method
    request.httpBody = body
    request.setValue("application/json", forHTTPHeaderField: "Content-Type")
    let (data, response) = try await URLSession.shared.data(for: request)
    return ((response as? HTTPURLResponse)?.statusCode ?? -1, data)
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

/// URLSession WebSocket client that authenticates with a Bearer header.
private final class LoopbackPhoneClient: @unchecked Sendable {
    private let task: URLSessionWebSocketTask

    init(port: Int, token: DeviceToken) {
        var request = URLRequest(url: URL(string: "ws://127.0.0.1:\(port)\(MacroidConstants.wsPath)")!)
        request.setValue(token.authorizationHeader, forHTTPHeaderField: "Authorization")
        task = URLSession.shared.webSocketTask(with: request)
    }

    func connect() async throws {
        task.resume()
    }

    func send(_ envelope: AnyEnvelope) async throws {
        let data = try MacroidJSON.encode(envelope)
        try await task.send(.string(String(decoding: data, as: UTF8.self)))
    }

    func receive() async throws -> AnyEnvelope {
        let message = try await task.receive()
        switch message {
        case .data(let data):
            return try MacroidJSON.decode(AnyEnvelope.self, from: data)
        case .string(let text):
            return try MacroidJSON.decode(AnyEnvelope.self, from: Data(text.utf8))
        @unknown default:
            throw NSError(domain: "test", code: 2)
        }
    }

    func waitUntilClosed() async -> Int {
        do {
            _ = try await task.receive()
        } catch {
            // Close frames surface as receive errors.
        }
        return task.closeCode.rawValue
    }

    func cancel() {
        task.cancel(with: .goingAway, reason: nil)
    }
}
