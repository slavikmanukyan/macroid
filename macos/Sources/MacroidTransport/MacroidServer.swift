import Foundation
import MacroidProtocol
import Network

/// Tailscale-bound HTTP + WebSocket host (`NWListener` / `NWConnection`).
public final class MacroidServer: TailscaleBoundServer, PairingService, SessionSending, @unchecked Sendable {
    public let router: MessageRouter
    public let tokenStore: any TokenStore
    public let pairing: PairingManager
    public let sessions: SessionManager

    private let configuration: TransportConfiguration
    private let clock: any TransportClock
    private let queue = DispatchQueue(label: "dev.macroid.transport")
    private let state = ServerState()
    private let connections = ConnectionLimiter()

    public var bindAddress: String { configuration.bindAddress }

    public var endpoint: PeerEndpoint {
        PeerEndpoint(host: configuration.advertisedHost, port: boundPort)
    }

    public var boundPort: Int {
        state.withLock { $0.port ?? configuration.advertisedPort }
    }

    public init(
        configuration: TransportConfiguration,
        tokenStore: any TokenStore = InMemoryTokenStore(),
        router: MessageRouter = MessageRouter(),
        clock: any TransportClock = SystemTransportClock()
    ) throws {
        try configuration.validate()
        self.configuration = configuration
        self.tokenStore = tokenStore
        self.router = router
        self.clock = clock
        self.pairing = PairingManager(
            tokenStore: tokenStore,
            identity: configuration.identity,
            advertisedHost: configuration.advertisedHost,
            clock: clock,
            codeTTL: configuration.pairingCodeTTL,
            rateLimitWindow: configuration.pairingRateLimitWindow,
            maxAttempts: configuration.pairingMaxAttempts
        )
        self.sessions = SessionManager(
            router: router,
            identity: configuration.identity,
            clock: clock,
            heartbeatInterval: configuration.heartbeatInterval,
            heartbeatTimeout: configuration.heartbeatTimeout,
            helloTimeout: configuration.helloTimeout,
            maxFrameBytes: configuration.maxFrameBytes
        )
    }

    public func start() async throws {
        try configuration.validate()
        if state.withLock({ $0.listener != nil }) {
            return
        }

        let port: NWEndpoint.Port = configuration.port == 0
            ? .any
            : NWEndpoint.Port(rawValue: configuration.port)!
        let parameters = NWParameters.tcp
        parameters.allowLocalEndpointReuse = true
        parameters.requiredLocalEndpoint = NWEndpoint.hostPort(
            host: NWEndpoint.Host(configuration.bindAddress),
            port: port
        )
        // Keep NWProtocolWebSocket in the stack documentation: the host speaks
        // RFC 6455 on the upgraded TCP connection so HTTP and WS can share 17490.
        let websocket = NWProtocolWebSocket.Options()
        websocket.autoReplyPing = true
        websocket.maximumMessageSize = configuration.maxFrameBytes
        _ = websocket

        // The listen port already lives on requiredLocalEndpoint. Passing that
        // same fixed port to NWListener fails with POSIX EINVAL on macOS.
        let listener = try NWListener(using: parameters, on: .any)
        listener.newConnectionHandler = { [weak self] connection in
            guard let self else {
                connection.cancel()
                return
            }
            Task { await self.accept(connection) }
        }

        try await withCheckedThrowingContinuation { (continuation: CheckedContinuation<Void, Error>) in
            let resumed = ResumeFlag()
            listener.stateUpdateHandler = { [weak self] state in
                switch state {
                case .ready:
                    if resumed.take() {
                        continuation.resume()
                    }
                case .failed(let error):
                    if resumed.take() {
                        continuation.resume(throwing: error)
                    }
                    self?.state.withLock { $0.listener = nil }
                case .cancelled:
                    if resumed.take() {
                        continuation.resume(throwing: TransportError.notOnTailnet("listener cancelled"))
                    }
                default:
                    break
                }
            }
            listener.start(queue: queue)
            self.state.withLock { snapshot in
                snapshot.listener = listener
                snapshot.startedAt = clock.now()
            }
        }

        let assigned = Int(listener.port?.rawValue ?? configuration.port)
        state.withLock { $0.port = assigned == 0 ? configuration.advertisedPort : assigned }
        TransportLog.info("listening on \(configuration.bindAddress):\(boundPort)")
    }

    public func stop() async throws {
        let listener = state.withLock { snapshot -> NWListener? in
            let current = snapshot.listener
            snapshot.listener = nil
            return current
        }
        listener?.cancel()
        await sessions.closeAll()
        TransportLog.info("server stopped")
    }

    public func beginPairing() async throws -> PairingQR {
        await pairing.beginPairing(port: boundPort)
    }

    public func completePairing(_ request: PairingRequest) async throws -> PairingResponse {
        do {
            return try await pairing.completePairing(request, wsPort: boundPort)
        } catch PairingFailure.invalidPayload {
            throw TransportError.pairingCodeInvalid
        } catch PairingFailure.invalidCode {
            throw TransportError.pairingCodeInvalid
        } catch PairingFailure.rateLimited {
            throw TransportError.pairingRateLimited
        } catch PairingFailure.alreadyPaired {
            throw TransportError.alreadyPaired
        }
    }

    public func revoke(token: DeviceToken) async throws {
        let device = try await pairing.revoke(token: token)
        await sessions.close(deviceId: device.deviceId, reason: .unauthorized)
    }

    public func invalidateActivePairing() async {
        await pairing.invalidateActivePairing()
    }

    public func pairedDevices() async -> [PairedDevice] {
        (try? await tokenStore.allDevices()) ?? []
    }

    public func send(_ envelope: AnyEnvelope) async throws {
        try await sessions.send(envelope)
    }

    public func send(_ envelope: AnyEnvelope, to deviceId: LowercaseUUID) async throws {
        try await sessions.send(envelope, to: deviceId)
    }

    public func sessionEvents() async -> AsyncStream<SessionEvent> {
        await sessions.events()
    }

    public func pairingEvents() async -> AsyncStream<PairingEvent> {
        await pairing.events()
    }

    private func accept(_ connection: NWConnection) async {
        let io = NWConnectionIO(connection: connection, queue: queue)
        io.start()
        if !connections.tryAcquire(limit: configuration.maxConcurrentConnections) {
            TransportLog.info("rejected connection: concurrency limit")
            try? await io.send(HTTPResponse.error(status: 503, reason: "Service Unavailable", code: "too_many_connections").serialize())
            io.cancel()
            return
        }
        var handedToSession = false
        defer {
            if !handedToSession {
                connections.release()
            }
        }
        let remote = io.remoteHost.map(SourceAddress.normalize) ?? ""
        if !SourceAddress.isAllowed(remote, allowLoopback: configuration.allowLoopback) {
            TransportLog.info("rejected source outside tailnet")
            try? await io.send(HTTPResponse.error(status: 403, reason: "Forbidden", code: "not_on_tailnet").serialize())
            io.cancel()
            return
        }

        let request: HTTPRequest
        do {
            request = try await io.readHTTPRequest(
                maxHeaderBytes: configuration.maxHTTPHeaderBytes,
                maxBodyBytes: configuration.maxHTTPBodyBytes,
                timeout: configuration.httpReadTimeout
            )
        } catch {
            io.cancel()
            return
        }

        if request.path == MacroidConstants.wsPath {
            handedToSession = await handleWebSocketUpgrade(request, io: io)
            return
        }

        let response = await route(request)
        try? await io.send(response.serialize())
        io.cancel()
    }

    private func route(_ request: HTTPRequest) async -> HTTPResponse {
        switch (request.method, request.path) {
        case ("GET", MacroidConstants.healthPath):
            return healthResponse()
        case ("GET", MacroidConstants.capabilitiesPath):
            return await capabilitiesResponse(request)
        case ("POST", MacroidConstants.pairPath):
            return await pairResponse(request)
        case ("DELETE", MacroidConstants.pairPath):
            return await unpairResponse(request)
        default:
            if request.path.hasPrefix("/v1/") {
                return HTTPResponse.error(status: 404, reason: "Not Found", code: "not_found")
            }
            return HTTPResponse.error(status: 404, reason: "Not Found", code: "not_found")
        }
    }

    private func healthResponse() -> HTTPResponse {
        let started = state.withLock { $0.startedAt } ?? clock.now()
        let uptime = max(0, Int(clock.now().timeIntervalSince(started)))
        let body = HealthResponse(
            status: "ok",
            protocolVersion: MacroidConstants.protocolVersion,
            appVersion: configuration.identity.appVersion,
            deviceId: configuration.identity.deviceId,
            uptimeSeconds: uptime
        )
        do {
            return HTTPResponse.json(status: 200, reason: "OK", body: try MacroidJSON.encode(body))
        } catch {
            return HTTPResponse.error(status: 500, reason: "Internal Server Error", code: "encode_failed")
        }
    }

    private func capabilitiesResponse(_ request: HTTPRequest) async -> HTTPResponse {
        do {
            _ = try await pairing.authenticate(request.authorization)
            return HTTPResponse.json(
                status: 200,
                reason: "OK",
                body: try MacroidJSON.encode(configuration.identity.hello)
            )
        } catch {
            return HTTPResponse.error(status: 401, reason: "Unauthorized", code: "unauthorized")
        }
    }

    private func pairResponse(_ request: HTTPRequest) async -> HTTPResponse {
        if await pairing.isRateLimited() {
            await pairing.invalidateForLockout()
            return HTTPResponse.rateLimited(retryAfterSeconds: await pairing.retryAfterSeconds())
        }
        let decoded: PairingRequest
        do {
            decoded = try MacroidJSON.decode(PairingRequest.self, from: request.body)
        } catch {
            await pairing.recordInvalidPayload()
            if await pairing.isRateLimited() {
                return HTTPResponse.rateLimited(retryAfterSeconds: await pairing.retryAfterSeconds())
            }
            return HTTPResponse.error(status: 400, reason: "Bad Request", code: "invalid_pairing_payload")
        }
        do {
            let response = try await pairing.completePairing(decoded, wsPort: boundPort)
            return HTTPResponse.json(status: 200, reason: "OK", body: try MacroidJSON.encode(response))
        } catch PairingFailure.invalidPayload {
            return HTTPResponse.error(status: 400, reason: "Bad Request", code: "invalid_pairing_payload")
        } catch PairingFailure.invalidCode {
            return HTTPResponse.error(status: 401, reason: "Unauthorized", code: "invalid_pairing_code")
        } catch PairingFailure.alreadyPaired {
            return HTTPResponse.error(status: 409, reason: "Conflict", code: "already_paired")
        } catch PairingFailure.rateLimited {
            return HTTPResponse.rateLimited(retryAfterSeconds: await pairing.retryAfterSeconds())
        } catch {
            return HTTPResponse.error(status: 500, reason: "Internal Server Error", code: "pair_failed")
        }
    }

    private func unpairResponse(_ request: HTTPRequest) async -> HTTPResponse {
        do {
            let device = try await pairing.authenticate(request.authorization)
            try await pairing.revoke(token: DeviceToken(device.token))
            await sessions.close(deviceId: device.deviceId, reason: .unauthorized)
            return HTTPResponse.empty(status: 204, reason: "No Content")
        } catch {
            return HTTPResponse.error(status: 401, reason: "Unauthorized", code: "unauthorized")
        }
    }

    /// Returns `true` when the TCP connection was handed to [SessionManager].
    private func handleWebSocketUpgrade(_ request: HTTPRequest, io: NWConnectionIO) async -> Bool {
        guard request.method == "GET", request.wantsWebSocketUpgrade else {
            try? await io.send(HTTPResponse.error(status: 400, reason: "Bad Request", code: "upgrade_required").serialize())
            io.cancel()
            return false
        }
        if request.hasQueryString {
            try? await io.send(HTTPResponse.error(status: 401, reason: "Unauthorized", code: "unauthorized").serialize())
            io.cancel()
            return false
        }
        guard let key = request.header("sec-websocket-key"), !key.isEmpty else {
            try? await io.send(HTTPResponse.error(status: 400, reason: "Bad Request", code: "missing_websocket_key").serialize())
            io.cancel()
            return false
        }
        if let version = request.header("sec-websocket-version"), version != "13" {
            try? await io.send(HTTPResponse.error(status: 400, reason: "Bad Request", code: "unsupported_websocket_version").serialize())
            io.cancel()
            return false
        }
        let device: PairedDevice
        do {
            device = try await pairing.authenticate(request.authorization)
        } catch {
            try? await io.send(HTTPResponse.error(status: 401, reason: "Unauthorized", code: "unauthorized").serialize())
            io.cancel()
            return false
        }
        let accept = WebSocketAccept.value(for: key)
        do {
            try await io.send(HTTPCodec.switchingProtocols(accept: accept))
        } catch {
            io.cancel()
            return false
        }
        let limiter = connections
        let released = ResumeFlag()
        await sessions.attach(io: io, device: device) {
            if released.take() {
                limiter.release()
            }
        }
        return true
    }
}

/// Caps in-flight TCP connections so a tailnet peer cannot exhaust file descriptors.
final class ConnectionLimiter: @unchecked Sendable {
    private let lock = NSLock()
    private var count = 0

    func tryAcquire(limit: Int) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        if count >= limit { return false }
        count += 1
        return true
    }

    func release() {
        lock.lock()
        defer { lock.unlock() }
        if count > 0 { count -= 1 }
    }
}

private struct ServerSnapshot {
    var listener: NWListener?
    var port: Int?
    var startedAt: Date?
}

private final class ServerState: @unchecked Sendable {
    private let lock = NSLock()
    private var snapshot = ServerSnapshot()

    func withLock<T>(_ body: (inout ServerSnapshot) -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body(&snapshot)
    }
}

private final class ResumeFlag: @unchecked Sendable {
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
