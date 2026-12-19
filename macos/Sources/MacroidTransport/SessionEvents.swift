import Foundation
import MacroidProtocol

public enum SessionDisconnectReason: String, Sendable, Equatable {
    case normal
    case unauthorized
    case protocolError
    case capabilityMismatch
    case heartbeatTimeout
    case frameTooLarge
    case peerClosed
    case replaced
}

public enum SessionEvent: Sendable, Equatable {
    case connected(deviceId: LowercaseUUID)
    case disconnected(deviceId: LowercaseUUID, reason: SessionDisconnectReason)
    case reconnected(deviceId: LowercaseUUID)
}

/// Outbound path used by feature handlers to reply on the active socket.
public protocol SessionSending: Sendable {
    func send(_ envelope: AnyEnvelope) async throws
    func send(_ envelope: AnyEnvelope, to deviceId: LowercaseUUID) async throws
}
