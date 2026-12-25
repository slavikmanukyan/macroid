import Foundation
import MacroidProtocol

public enum PairingFailure: Error, Equatable, Sendable {
    case invalidPayload
    case invalidCode
    case rateLimited
    case alreadyPaired
}

public enum PairingInvalidationReason: String, Equatable, Sendable {
    case invalidCode
    case invalidPayload
    case alreadyPaired
    case rateLimited
}

public enum PairingEvent: Equatable, Sendable {
    case codeInvalidated(reason: PairingInvalidationReason)
    case rateLimited(retryAfterSeconds: Int)
}

/// Pairing codes, global 5/300s lockout, and token issuance.
public actor PairingManager {
    private let tokenStore: any TokenStore
    private let clock: any TransportClock
    private let identity: HostIdentity
    private let advertisedHost: String
    private let codeTTL: TimeInterval
    private let rateLimitWindow: TimeInterval
    private let maxAttempts: Int

    private var activeCode: String?
    private var codeExpiresAt: Date?
    private var failureTimestamps: [Date] = []
    private var eventContinuations: [UUID: AsyncStream<PairingEvent>.Continuation] = [:]

    public init(
        tokenStore: any TokenStore,
        identity: HostIdentity,
        advertisedHost: String,
        clock: any TransportClock = SystemTransportClock(),
        codeTTL: TimeInterval = MacroidConstants.pairingTTLSeconds,
        rateLimitWindow: TimeInterval = MacroidConstants.pairingTTLSeconds,
        maxAttempts: Int = MacroidConstants.pairingMaxAttempts
    ) {
        self.tokenStore = tokenStore
        self.identity = identity
        self.advertisedHost = advertisedHost
        self.clock = clock
        self.codeTTL = codeTTL
        self.rateLimitWindow = rateLimitWindow
        self.maxAttempts = maxAttempts
    }

    public func events() -> AsyncStream<PairingEvent> {
        AsyncStream { continuation in
            let id = UUID()
            eventContinuations[id] = continuation
            continuation.onTermination = { [weak self] _ in
                Task { await self?.removeContinuation(id) }
            }
        }
    }

    public func beginPairing(port: Int) -> PairingQR {
        let code = SecureRandom.pairingCode()
        let now = clock.now()
        activeCode = code
        codeExpiresAt = now.addingTimeInterval(codeTTL)
        TransportLog.info("pairing code issued")
        return PairingQR(
            host: advertisedHost,
            port: port,
            pairingCode: code,
            deviceId: identity.deviceId,
            expiresAt: codeExpiresAt
        )
    }

    public func currentCode() -> String? {
        pruneExpiredCode()
        return activeCode
    }

    public func invalidateActivePairing() {
        invalidateActiveCode()
    }

    public func isRateLimited() -> Bool {
        pruneFailures()
        return failureTimestamps.count >= maxAttempts
    }

    public func retryAfterSeconds() -> Int {
        pruneFailures()
        guard failureTimestamps.count >= maxAttempts, let oldest = failureTimestamps.min() else {
            return Int(rateLimitWindow)
        }
        let remaining = rateLimitWindow - clock.now().timeIntervalSince(oldest)
        return max(1, Int(ceil(remaining)))
    }

    public func invalidateForLockout() {
        pruneFailures()
        if failureTimestamps.count >= maxAttempts {
            invalidateActiveCode()
            emit(.rateLimited(retryAfterSeconds: retryAfterSeconds()))
        }
    }

    /// Schema-invalid bodies count as failures and invalidate the active code.
    public func recordInvalidPayload() {
        invalidateActiveCode()
        recordFailure()
        emitFailureEvent(defaultReason: .invalidPayload)
    }

    public func completePairing(_ request: PairingRequest, wsPort: Int) async throws -> PairingResponse {
        pruneFailures()
        if failureTimestamps.count >= maxAttempts {
            invalidateActiveCode()
            emit(.rateLimited(retryAfterSeconds: retryAfterSeconds()))
            throw PairingFailure.rateLimited
        }

        guard PairingRequestValidation.validate(request) else {
            invalidateActiveCode()
            recordFailure()
            emitFailureEvent(defaultReason: .invalidPayload)
            throw PairingFailure.invalidPayload
        }

        pruneExpiredCode()
        let expected = activeCode ?? ""
        let matches = ConstantTime.equals(request.pairingCode, expected)
        let unexpired = codeExpiresAt.map { clock.now() < $0 } ?? false
        guard matches && unexpired && activeCode != nil else {
            invalidateActiveCode()
            recordFailure()
            emitFailureEvent(defaultReason: .invalidCode)
            throw PairingFailure.invalidCode
        }

        if try await tokenStore.device(id: request.deviceId) != nil {
            invalidateActiveCode()
            emit(.codeInvalidated(reason: .alreadyPaired))
            throw PairingFailure.alreadyPaired
        }

        let token = SecureRandom.deviceToken()
        let record = PairedDevice(
            deviceId: request.deviceId,
            deviceName: request.deviceName,
            platform: request.platform,
            appVersion: request.appVersion,
            token: token.raw,
            pairedAt: clock.now()
        )
        try await tokenStore.save(record)
        invalidateActiveCode()
        TransportLog.info("pairing succeeded for device \(request.deviceId.description)")

        let host = TailscaleHost.urlHost(advertisedHost)
        return PairingResponse(
            deviceToken: token.raw,
            peerDeviceId: identity.deviceId,
            peerDeviceName: identity.deviceName,
            protocolVersion: MacroidConstants.protocolVersion,
            wsUrl: "ws://\(host):\(wsPort)\(MacroidConstants.wsPath)"
        )
    }

    public func authenticate(_ header: String?) async throws -> PairedDevice {
        guard let token = Self.bearerToken(from: header) else {
            throw TransportError.unauthorized
        }
        guard TokenFormat.isWellFormed(token.raw) else {
            throw TransportError.unauthorized
        }
        guard let device = try await tokenStore.device(token: token) else {
            throw TransportError.unauthorized
        }
        return device
    }

    @discardableResult
    public func revoke(token: DeviceToken) async throws -> PairedDevice {
        guard let device = try await tokenStore.device(token: token) else {
            throw TransportError.unauthorized
        }
        try await tokenStore.revoke(token: token)
        TransportLog.info("pairing revoked")
        return device
    }

    public static func bearerToken(from header: String?) -> DeviceToken? {
        guard let header else { return nil }
        let trimmed = header.trimmingCharacters(in: .whitespaces)
        let prefix = "Bearer "
        guard trimmed.count > prefix.count else { return nil }
        guard trimmed.lowercased().hasPrefix("bearer ") else { return nil }
        let raw = String(trimmed.dropFirst(prefix.count)).trimmingCharacters(in: .whitespaces)
        guard !raw.isEmpty else { return nil }
        return DeviceToken(raw)
    }

    private func invalidateActiveCode() {
        activeCode = nil
        codeExpiresAt = nil
    }

    private func recordFailure() {
        pruneFailures()
        failureTimestamps.append(clock.now())
        if failureTimestamps.count >= maxAttempts {
            invalidateActiveCode()
            TransportLog.info("pairing locked out after \(maxAttempts) failures")
        }
    }

    private func pruneFailures() {
        let cutoff = clock.now().addingTimeInterval(-rateLimitWindow)
        failureTimestamps.removeAll { $0 <= cutoff }
    }

    private func pruneExpiredCode() {
        guard let expires = codeExpiresAt else { return }
        if clock.now() >= expires {
            invalidateActiveCode()
        }
    }

    private func emitFailureEvent(defaultReason: PairingInvalidationReason) {
        if failureTimestamps.count >= maxAttempts {
            emit(.rateLimited(retryAfterSeconds: retryAfterSeconds()))
        } else {
            emit(.codeInvalidated(reason: defaultReason))
        }
    }

    private func emit(_ event: PairingEvent) {
        for continuation in eventContinuations.values {
            continuation.yield(event)
        }
    }

    private func removeContinuation(_ id: UUID) {
        eventContinuations.removeValue(forKey: id)
    }
}
