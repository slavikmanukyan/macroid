import Foundation
import MacroidProtocol

/// Tracks live WebSocket sessions, heartbeats, and reconnect notifications.
public actor SessionManager {
    private let router: MessageRouter
    private let identity: HostIdentity
    private let clock: any TransportClock
    private let heartbeatInterval: TimeInterval
    private let heartbeatTimeout: TimeInterval
    private let helloTimeout: TimeInterval
    private let maxFrameBytes: Int

    private var sessions: [LowercaseUUID: LiveSession] = [:]
    private var previouslyConnected: Set<LowercaseUUID> = []
    private var eventContinuations: [UUID: AsyncStream<SessionEvent>.Continuation] = [:]

    public init(
        router: MessageRouter,
        identity: HostIdentity,
        clock: any TransportClock = SystemTransportClock(),
        heartbeatInterval: TimeInterval = MacroidConstants.heartbeatIntervalSeconds,
        heartbeatTimeout: TimeInterval = MacroidConstants.heartbeatTimeoutSeconds,
        helloTimeout: TimeInterval = 10,
        maxFrameBytes: Int = MacroidConstants.maxFrameBytes
    ) {
        self.router = router
        self.identity = identity
        self.clock = clock
        self.heartbeatInterval = heartbeatInterval
        self.heartbeatTimeout = heartbeatTimeout
        self.helloTimeout = helloTimeout
        self.maxFrameBytes = maxFrameBytes
    }

    public func events() -> AsyncStream<SessionEvent> {
        AsyncStream { continuation in
            let id = UUID()
            eventContinuations[id] = continuation
            continuation.onTermination = { [weak self] _ in
                Task { await self?.removeContinuation(id) }
            }
        }
    }

    func attach(io: NWConnectionIO, device: PairedDevice, onClose: (@Sendable () -> Void)? = nil) async {
        if let existing = sessions[device.deviceId] {
            await close(session: existing, reason: .replaced, notify: true)
        }
        var session = LiveSession(
            id: UUID(),
            device: device,
            io: io,
            assembler: WebSocketAssembler(maxFrameBytes: maxFrameBytes),
            lastActivity: clock.now(),
            helloReceived: false,
            onClose: onClose
        )
        sessions[device.deviceId] = session
        do {
            try await sendHello(on: session)
        } catch {
            await close(session: session, reason: .peerClosed, notify: false)
            return
        }
        session.helloTask = startHelloWatch(deviceId: device.deviceId, sessionId: session.id)
        session.heartbeatTask = startHeartbeat(deviceId: device.deviceId, sessionId: session.id)
        // A reconnect may have replaced this session while `sendHello` was in flight.
        guard sessions[device.deviceId]?.id == session.id else {
            session.helloTask?.cancel()
            session.heartbeatTask?.cancel()
            session.io.cancel()
            session.onClose?()
            return
        }
        sessions[device.deviceId] = session
        await readLoop(deviceId: device.deviceId, sessionId: session.id)
    }

    public func close(deviceId: LowercaseUUID, reason: SessionDisconnectReason) async {
        guard let session = sessions[deviceId] else { return }
        await close(session: session, reason: reason, notify: true)
    }

    public func send(_ envelope: AnyEnvelope) async throws {
        guard let session = sessions.values.first else {
            throw TransportError.unauthorized
        }
        try await send(envelope, on: session)
    }

    public func send(_ envelope: AnyEnvelope, to deviceId: LowercaseUUID) async throws {
        guard let session = sessions[deviceId] else {
            throw TransportError.unauthorized
        }
        try await send(envelope, on: session)
    }

    public func closeAll() async {
        for session in Array(sessions.values) {
            await close(session: session, reason: .normal, notify: true)
        }
        sessions.removeAll()
    }

    public func activeDeviceIds() -> [LowercaseUUID] {
        Array(sessions.keys)
    }

    private func readLoop(deviceId: LowercaseUUID, sessionId: UUID) async {
        while let session = sessions[deviceId], session.id == sessionId {
            do {
                let frame = try await session.io.readWebSocketFrame(maxFrameBytes: maxFrameBytes)
                try await handle(frame: frame, deviceId: deviceId, sessionId: sessionId)
            } catch WebSocketCodecError.frameTooLarge {
                if let live = sessions[deviceId], live.id == sessionId {
                    await close(session: live, reason: .frameTooLarge, notify: true)
                }
                return
            } catch WebSocketCodecError.protocolError, WebSocketCodecError.unmaskedClientFrame {
                if let live = sessions[deviceId], live.id == sessionId {
                    await close(session: live, reason: .protocolError, notify: true)
                }
                return
            } catch {
                if let live = sessions[deviceId], live.id == sessionId {
                    await close(session: live, reason: .peerClosed, notify: true)
                }
                return
            }
        }
    }

    private func handle(frame: WebSocketFrame, deviceId: LowercaseUUID, sessionId: UUID) async throws {
        guard var session = sessions[deviceId], session.id == sessionId else { return }
        let event = try session.assembler.push(frame)
        sessions[deviceId] = session
        switch event {
        case .needMore:
            return
        case .ping(let payload):
            try await session.io.send(WebSocketCodec.encode(opcode: .pong, payload: payload))
            touch(deviceId, sessionId: sessionId)
        case .pong:
            touch(deviceId, sessionId: sessionId)
        case .close:
            await close(session: session, reason: .normal, notify: true)
        case .binary:
            await close(session: session, reason: .protocolError, notify: true)
        case .text(let data):
            try await handleText(data, deviceId: deviceId, sessionId: sessionId)
        }
    }

    private func handleText(_ data: Data, deviceId: LowercaseUUID, sessionId: UUID) async throws {
        guard var session = sessions[deviceId], session.id == sessionId else { return }
        let envelope: AnyEnvelope
        do {
            envelope = try MacroidJSON.decode(AnyEnvelope.self, from: data)
        } catch {
            await close(session: session, reason: .protocolError, notify: true)
            return
        }
        if envelope.version != MacroidConstants.protocolVersion {
            await close(session: session, reason: .protocolError, notify: true)
            return
        }
        touch(deviceId, sessionId: sessionId)
        guard let live = sessions[deviceId], live.id == sessionId else { return }
        session = live

        if envelope.sourceDeviceId != session.device.deviceId {
            await close(session: session, reason: .unauthorized, notify: true)
            return
        }

        if !session.helloReceived {
            guard envelope.type == .deviceHello else {
                await close(session: session, reason: .protocolError, notify: true)
                return
            }
            try await completeHello(envelope, session: &session)
            sessions[deviceId] = session
            return
        }

        switch envelope.type {
        case .ping:
            try await replyPong(to: envelope, session: session)
        case .pong:
            break
        case .deviceHello:
            try await completeHello(envelope, session: &session)
            sessions[deviceId] = session
        default:
            await router.dispatch(envelope)
        }
    }

    private func completeHello(_ envelope: AnyEnvelope, session: inout LiveSession) async throws {
        let hello: DeviceHello
        do {
            hello = try decodePayload(DeviceHello.self, from: envelope.payload)
        } catch {
            await close(session: session, reason: .protocolError, notify: true)
            return
        }
        if hello.deviceId != envelope.sourceDeviceId || hello.deviceId != session.device.deviceId {
            await close(session: session, reason: .unauthorized, notify: true)
            return
        }
        if hello.protocolVersion != MacroidConstants.protocolVersion {
            await close(session: session, reason: .protocolError, notify: true)
            return
        }
        let peerCaps = Set(hello.capabilities)
        let localCaps = Set(identity.capabilities)
        if !peerCaps.contains("clipboard.text") || !localCaps.contains("clipboard.text") {
            await close(session: session, reason: .capabilityMismatch, notify: true)
            return
        }
        let firstHello = !session.helloReceived
        session.helloReceived = true
        session.peerHello = hello
        if firstHello {
            session.helloTask?.cancel()
            session.helloTask = nil
            let deviceId = session.device.deviceId
            if previouslyConnected.contains(deviceId) {
                emit(.reconnected(deviceId: deviceId))
            } else {
                emit(.connected(deviceId: deviceId))
            }
            previouslyConnected.insert(deviceId)
        }
        await router.dispatch(envelope)
    }

    private func replyPong(to envelope: AnyEnvelope, session: LiveSession) async throws {
        let heartbeat = (try? decodePayload(Heartbeat.self, from: envelope.payload)) ?? Heartbeat()
        let pong = Heartbeat(nonce: heartbeat.nonce, sentAt: clock.now())
        let reply = AnyEnvelope(
            type: .pong,
            timestamp: clock.now(),
            sourceDeviceId: identity.deviceId,
            payload: try encodePayload(pong)
        )
        try await send(reply, on: session)
        await router.dispatch(envelope)
    }

    private func sendHello(on session: LiveSession) async throws {
        let envelope = AnyEnvelope(
            type: .deviceHello,
            timestamp: clock.now(),
            sourceDeviceId: identity.deviceId,
            payload: try encodePayload(identity.hello)
        )
        try await send(envelope, on: session)
    }

    private func send(_ envelope: AnyEnvelope, on session: LiveSession) async throws {
        let data = try MacroidJSON.encode(envelope)
        if data.count > maxFrameBytes {
            throw TransportError.frameTooLarge
        }
        try await session.io.send(WebSocketCodec.encode(opcode: .text, payload: data))
    }

    private func startHelloWatch(deviceId: LowercaseUUID, sessionId: UUID) -> Task<Void, Never> {
        let timeout = helloTimeout
        return Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(timeout * 1_000_000_000))
            guard !Task.isCancelled else { return }
            await self?.enforceHelloTimeout(deviceId, sessionId: sessionId)
        }
    }

    private func enforceHelloTimeout(_ deviceId: LowercaseUUID, sessionId: UUID) async {
        guard let session = sessions[deviceId], session.id == sessionId, !session.helloReceived else { return }
        await close(session: session, reason: .protocolError, notify: true)
    }

    private func startHeartbeat(deviceId: LowercaseUUID, sessionId: UUID) -> Task<Void, Never> {
        let interval = heartbeatInterval
        return Task { [weak self] in
            while let self, !Task.isCancelled {
                try? await Task.sleep(nanoseconds: UInt64(interval * 1_000_000_000))
                guard !Task.isCancelled else { return }
                let alive = await self.heartbeatTick(deviceId, sessionId: sessionId)
                if !alive { return }
            }
        }
    }

    private func heartbeatTick(_ deviceId: LowercaseUUID, sessionId: UUID) async -> Bool {
        guard let session = sessions[deviceId], session.id == sessionId else { return false }
        let elapsed = clock.now().timeIntervalSince(session.lastActivity)
        if elapsed >= heartbeatTimeout {
            await close(session: session, reason: .heartbeatTimeout, notify: true)
            return false
        }
        let pingPayload: JSONValue
        do {
            pingPayload = try encodePayload(Heartbeat(sentAt: clock.now()))
        } catch {
            return true
        }
        let ping = AnyEnvelope(
            type: .ping,
            timestamp: clock.now(),
            sourceDeviceId: identity.deviceId,
            payload: pingPayload
        )
        try? await send(ping, on: session)
        return sessions[deviceId]?.id == sessionId
    }

    private func touch(_ deviceId: LowercaseUUID, sessionId: UUID) {
        guard var session = sessions[deviceId], session.id == sessionId else { return }
        session.lastActivity = clock.now()
        sessions[deviceId] = session
    }

    private func close(session: LiveSession, reason: SessionDisconnectReason, notify: Bool) async {
        if let live = sessions[session.device.deviceId], live.id == session.id {
            live.helloTask?.cancel()
            live.heartbeatTask?.cancel()
        }
        session.helloTask?.cancel()
        session.heartbeatTask?.cancel()
        let code: UInt16
        switch reason {
        case .normal, .replaced, .peerClosed:
            code = WebSocketCloseCode.normal
        case .unauthorized:
            code = WebSocketCloseCode.unauthorized
        case .protocolError:
            code = WebSocketCloseCode.protocolError
        case .capabilityMismatch:
            code = WebSocketCloseCode.capabilityMismatch
        case .heartbeatTimeout:
            code = WebSocketCloseCode.heartbeatTimeout
        case .frameTooLarge:
            code = WebSocketCloseCode.frameTooLarge
        }
        try? await session.io.send(WebSocketCodec.encodeClose(code: code))
        session.io.cancel()
        session.onClose?()
        if sessions[session.device.deviceId]?.id == session.id {
            sessions.removeValue(forKey: session.device.deviceId)
        }
        if notify {
            emit(.disconnected(deviceId: session.device.deviceId, reason: reason))
        }
        TransportLog.info("session closed (\(reason.rawValue))")
    }

    private func emit(_ event: SessionEvent) {
        for continuation in eventContinuations.values {
            continuation.yield(event)
        }
    }

    private func removeContinuation(_ id: UUID) {
        eventContinuations.removeValue(forKey: id)
    }
}

private struct LiveSession {
    var id: UUID
    var device: PairedDevice
    var io: NWConnectionIO
    var assembler: WebSocketAssembler
    var lastActivity: Date
    var helloReceived: Bool
    var peerHello: DeviceHello?
    var helloTask: Task<Void, Never>?
    var heartbeatTask: Task<Void, Never>?
    var onClose: (@Sendable () -> Void)?
}

func encodePayload<T: Encodable>(_ value: T) throws -> JSONValue {
    let data = try MacroidJSON.encode(value)
    return try MacroidJSON.decode(JSONValue.self, from: data)
}

func decodePayload<T: Decodable>(_ type: T.Type, from payload: JSONValue) throws -> T {
    let data = try JSONSerialization.data(withJSONObject: foundationJSON(payload), options: [])
    return try MacroidJSON.decode(type, from: data)
}

private func foundationJSON(_ value: JSONValue) -> Any {
    switch value {
    case .object(let object):
        return object.mapValues(foundationJSON)
    case .array(let array):
        return array.map(foundationJSON)
    case .string(let string):
        return string
    case .number(let number):
        if number.rounded() == number,
           number >= Double(Int.min),
           number <= Double(Int.max) {
            return Int(number)
        }
        return number
    case .bool(let flag):
        return flag
    case .null:
        return NSNull()
    }
}
