import Foundation
import MacroidProtocol
import Network
import XCTest
@testable import MacroidTransport

enum TestSupport {
    static let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
    static let hostId = LowercaseUUID(string: "11111111-1111-4111-8111-111111111111")!

    static func identity() -> HostIdentity {
        HostIdentity(
            deviceId: hostId,
            deviceName: "My Mac",
            appVersion: "0.1.0"
        )
    }

    static func pairingRequest(code: String, deviceId: LowercaseUUID = phoneId) -> PairingRequest {
        PairingRequest(
            pairingCode: code,
            deviceId: deviceId,
            deviceName: "My Phone",
            platform: .android,
            appVersion: "0.1.0"
        )
    }

    static func makeServer(
        clock: any TransportClock = SystemTransportClock(),
        pairingCodeTTL: TimeInterval = MacroidConstants.pairingTTLSeconds,
        heartbeatInterval: TimeInterval = MacroidConstants.heartbeatIntervalSeconds,
        heartbeatTimeout: TimeInterval = MacroidConstants.heartbeatTimeoutSeconds,
        helloTimeout: TimeInterval = 10,
        httpReadTimeout: TimeInterval = 10,
        maxConcurrentConnections: Int = MacroidConstants.maxConcurrentConnections
    ) throws -> MacroidServer {
        var configuration = TransportConfiguration.loopbackForTesting(identity: identity())
        configuration.pairingCodeTTL = pairingCodeTTL
        configuration.heartbeatInterval = heartbeatInterval
        configuration.heartbeatTimeout = heartbeatTimeout
        configuration.helloTimeout = helloTimeout
        configuration.httpReadTimeout = httpReadTimeout
        configuration.maxConcurrentConnections = maxConcurrentConnections
        return try MacroidServer(
            configuration: configuration,
            tokenStore: InMemoryTokenStore(),
            clock: clock
        )
    }

    static func http(
        port: Int,
        method: String,
        path: String,
        body: Data? = nil,
        headers: [String: String] = [:]
    ) async throws -> (Int, Data) {
        var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)\(path)")!)
        request.httpMethod = method
        request.httpBody = body
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        for (name, value) in headers {
            request.setValue(value, forHTTPHeaderField: name)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let status = (response as? HTTPURLResponse)?.statusCode ?? -1
        return (status, data)
    }

    static func httpResponse(
        port: Int,
        method: String,
        path: String,
        body: Data? = nil,
        headers: [String: String] = [:]
    ) async throws -> (Int, [String: String], Data) {
        var request = URLRequest(url: URL(string: "http://127.0.0.1:\(port)\(path)")!)
        request.httpMethod = method
        request.httpBody = body
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        for (name, value) in headers {
            request.setValue(value, forHTTPHeaderField: name)
        }
        let (data, response) = try await URLSession.shared.data(for: request)
        let http = response as? HTTPURLResponse
        var normalized: [String: String] = [:]
        for (name, value) in http?.allHeaderFields ?? [:] {
            normalized[String(describing: name).lowercased()] = String(describing: value)
        }
        return (http?.statusCode ?? -1, normalized, data)
    }

    static func pair(server: MacroidServer, code: String, deviceId: LowercaseUUID = phoneId) async throws -> (Int, PairingResponse?) {
        let payload = try MacroidJSON.encode(pairingRequest(code: code, deviceId: deviceId))
        let (status, data) = try await http(
            port: server.boundPort,
            method: "POST",
            path: MacroidConstants.pairPath,
            body: payload
        )
        let decoded = try? MacroidJSON.decode(PairingResponse.self, from: data)
        return (status, decoded)
    }
}

func withTimeout<T: Sendable>(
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

/// Minimal RFC 6455 client for auth, framing, and close-code assertions.
final class RawLoopbackClient: @unchecked Sendable {
    private let connection: NWConnection
    private let queue = DispatchQueue(label: "dev.macroid.transport.test")
    private var buffer = Data()

    init(port: Int) {
        connection = NWConnection(
            host: NWEndpoint.Host("127.0.0.1"),
            port: NWEndpoint.Port(rawValue: UInt16(port))!,
            using: .tcp
        )
    }

    func start() async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let flag = TestResumeFlag()
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if flag.take() { continuation.resume() }
                case .failed(let error):
                    if flag.take() { continuation.resume(throwing: error) }
                default:
                    break
                }
            }
            connection.start(queue: queue)
        }
    }

    func sendRaw(_ data: Data) async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            connection.send(content: data, completion: .contentProcessed { error in
                if let error {
                    continuation.resume(throwing: error)
                } else {
                    continuation.resume()
                }
            })
        }
    }

    func sendHTTP(_ text: String) async throws {
        try await sendRaw(Data(text.utf8))
    }

    func readHTTPResponse() async throws -> (Int, [String: String], Data) {
        while true {
            if let range = buffer.range(of: Data("\r\n\r\n".utf8)) {
                let headerData = buffer.subdata(in: 0..<range.lowerBound)
                let headerText = String(decoding: headerData, as: UTF8.self)
                let lines = headerText.split(separator: "\r\n", omittingEmptySubsequences: false)
                let status = Int(lines.first?.split(separator: " ").dropFirst().first ?? "") ?? -1
                var headers: [String: String] = [:]
                for line in lines.dropFirst() {
                    guard let colon = line.firstIndex(of: ":") else { continue }
                    let name = line[..<colon].trimmingCharacters(in: .whitespaces).lowercased()
                    let value = line[line.index(after: colon)...].trimmingCharacters(in: .whitespaces)
                    headers[name] = value
                }
                let bodyStart = range.upperBound
                let length = Int(headers["content-length"] ?? "0") ?? 0
                if buffer.count >= bodyStart + length {
                    let body = buffer.subdata(in: bodyStart..<(bodyStart + length))
                    buffer = Data(buffer.dropFirst(bodyStart + length))
                    return (status, headers, body)
                }
            }
            try await fill()
        }
    }

    func upgrade(path: String, headers: [String: String]) async throws -> Int {
        var lines = [
            "GET \(path) HTTP/1.1",
            "Host: 127.0.0.1",
            "Upgrade: websocket",
            "Connection: Upgrade",
            "Sec-WebSocket-Key: dGhlIHNhbXBsZSBub25jZQ==",
            "Sec-WebSocket-Version: 13"
        ]
        for (name, value) in headers {
            lines.append("\(name): \(value)")
        }
        lines.append("")
        lines.append("")
        try await sendHTTP(lines.joined(separator: "\r\n"))
        let (status, _, _) = try await readHTTPResponse()
        return status
    }

    func sendText(_ text: String) async throws {
        try await sendRaw(WebSocketCodec.encode(opcode: .text, payload: Data(text.utf8), mask: true))
    }

    func sendOversizedHeader(length: Int) async throws {
        var frame = Data()
        frame.append(0x81)
        frame.append(0x80 | 127)
        var value = UInt64(length).bigEndian
        withUnsafeBytes(of: &value) { frame.append(contentsOf: $0) }
        frame.append(contentsOf: [1, 2, 3, 4])
        try await sendRaw(frame)
    }

    func readFrame() async throws -> WebSocketFrame {
        while true {
            if let parsed = try WebSocketCodec.parseFrame(
                from: buffer,
                maxFrameBytes: MacroidConstants.maxFrameBytes + 16,
                requireMask: false
            ) {
                buffer = Data(buffer.dropFirst(parsed.1))
                return parsed.0
            }
            try await fill()
        }
    }

    func readTextEnvelope() async throws -> AnyEnvelope {
        while true {
            let frame = try await readFrame()
            if frame.opcode == .text {
                return try MacroidJSON.decode(AnyEnvelope.self, from: frame.payload)
            }
            if frame.opcode == .close {
                throw NSError(domain: "test", code: Int(WebSocketCodec.closeCode(from: frame.payload) ?? 0))
            }
        }
    }

    func readCloseCode() async throws -> UInt16 {
        while true {
            let frame = try await readFrame()
            if frame.opcode == .close {
                return WebSocketCodec.closeCode(from: frame.payload) ?? 0
            }
        }
    }

    func cancel() {
        connection.cancel()
    }

    private func fill() async throws {
        let chunk: Data = try await withCheckedThrowingContinuation { continuation in
            connection.receive(minimumIncompleteLength: 1, maximumLength: 64 * 1024) { data, _, isComplete, error in
                if let error {
                    continuation.resume(throwing: error)
                    return
                }
                if let data, !data.isEmpty {
                    continuation.resume(returning: data)
                    return
                }
                if isComplete {
                    continuation.resume(throwing: ConnectionIOError.closed)
                    return
                }
                continuation.resume(returning: Data())
            }
        }
        buffer.append(chunk)
    }
}

final class TestResumeFlag: @unchecked Sendable {
    private let lock = NSLock()
    private var consumed = false

    func take() -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if consumed { return false }
        consumed = true
        return true
    }
}

final class AckingClipboardHandler: MessageHandling, @unchecked Sendable {
    let namespace = "clipboard"
    private let server: MacroidServer

    init(server: MacroidServer) {
        self.server = server
    }

    func handle(_ envelope: AnyEnvelope) async {
        guard envelope.type == .clipboardUpdate else { return }
        do {
            let update = try decodePayload(ClipboardUpdate.self, from: envelope.payload)
            try update.validateInvariants()
            let ack = ClipboardAck(messageId: envelope.id, status: .applied)
            let reply = AnyEnvelope(
                type: .clipboardAck,
                sourceDeviceId: TestSupport.hostId,
                payload: try encodePayload(ack)
            )
            try await server.send(reply, to: envelope.sourceDeviceId)
        } catch {
            let ack = ClipboardAck(messageId: envelope.id, status: .rejected, reason: "hash_mismatch")
            let reply = AnyEnvelope(
                type: .clipboardAck,
                sourceDeviceId: TestSupport.hostId,
                payload: (try? encodePayload(ack)) ?? .object([:])
            )
            try? await server.send(reply, to: envelope.sourceDeviceId)
        }
    }
}

/// NWProtocolWebSocket client used for the authenticated happy path.
final class ProtocolWebSocketClient: @unchecked Sendable {
    private let connection: NWConnection
    private let queue = DispatchQueue(label: "dev.macroid.transport.wsclient")

    init(port: Int, token: DeviceToken?) {
        let options = NWProtocolWebSocket.Options()
        options.autoReplyPing = true
        options.maximumMessageSize = MacroidConstants.maxFrameBytes
        if let token {
            options.setAdditionalHeaders([("Authorization", token.authorizationHeader)])
        }
        let parameters = NWParameters.tcp
        parameters.defaultProtocolStack.applicationProtocols.insert(options, at: 0)
        let url = URL(string: "ws://127.0.0.1:\(port)\(MacroidConstants.wsPath)")!
        connection = NWConnection(to: .url(url), using: parameters)
    }

    func start() async throws {
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let flag = TestResumeFlag()
            connection.stateUpdateHandler = { state in
                switch state {
                case .ready:
                    if flag.take() { continuation.resume() }
                case .failed(let error):
                    if flag.take() { continuation.resume(throwing: error) }
                case .cancelled:
                    if flag.take() { continuation.resume(throwing: ConnectionIOError.closed) }
                default:
                    break
                }
            }
            connection.start(queue: queue)
        }
    }

    func send(_ envelope: AnyEnvelope) async throws {
        let data = try MacroidJSON.encode(envelope)
        let metadata = NWProtocolWebSocket.Metadata(opcode: .text)
        let context = NWConnection.ContentContext(identifier: "text", metadata: [metadata])
        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            connection.send(content: data, contentContext: context, isComplete: true, completion: .contentProcessed { error in
                if let error {
                    continuation.resume(throwing: error)
                } else {
                    continuation.resume()
                }
            })
        }
    }

    func receive() async throws -> AnyEnvelope {
        try await withCheckedThrowingContinuation { continuation in
            connection.receiveMessage { data, _, _, error in
                if let error {
                    continuation.resume(throwing: error)
                    return
                }
                guard let data else {
                    continuation.resume(throwing: ConnectionIOError.closed)
                    return
                }
                do {
                    continuation.resume(returning: try MacroidJSON.decode(AnyEnvelope.self, from: data))
                } catch {
                    continuation.resume(throwing: error)
                }
            }
        }
    }

    func cancel() {
        connection.cancel()
    }
}
