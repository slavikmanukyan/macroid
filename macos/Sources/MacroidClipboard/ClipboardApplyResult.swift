import Foundation
import MacroidProtocol

/// Outcome of applying an inbound clipboard snapshot, aligned with `clipboard.ack`.
public struct ClipboardApplyResult: Equatable, Sendable {
    public var status: ClipboardAckStatus
    /// Stable snake_case token when `status == .rejected` (`too_large`, `hash_mismatch`, …).
    public var reason: String?

    public init(status: ClipboardAckStatus, reason: String? = nil) {
        self.status = status
        self.reason = reason
    }

    public static let applied = ClipboardApplyResult(status: .applied)
    public static let duplicate = ClipboardApplyResult(status: .duplicate)

    public static func rejected(_ reason: String) -> ClipboardApplyResult {
        ClipboardApplyResult(status: .rejected, reason: reason)
    }

    public func ack(messageId: LowercaseUUID) -> ClipboardAck {
        ClipboardAck(messageId: messageId, status: status, reason: reason)
    }
}

/// Stable `clipboard.ack` reason tokens from PROTOCOL.md §6.3.
public enum ClipboardRejectReason: Sendable {
    public static let hashMismatch = "hash_mismatch"
    public static let byteLengthMismatch = "byte_length_mismatch"
    public static let tooLarge = "too_large"
    public static let unsupportedMime = "unsupported_mime"
    public static let sensitiveBlocked = "sensitive_blocked"
    public static let stale = "stale"
}

/// Inbound `clipboard.update` plus the envelope stamp used for LWW.
public struct InboundClipboard: Equatable, Sendable {
    public var update: ClipboardUpdate
    public var timestamp: Date
    public var sourceDeviceId: String

    public init(update: ClipboardUpdate, timestamp: Date, sourceDeviceId: String) {
        self.update = update
        self.timestamp = timestamp
        self.sourceDeviceId = sourceDeviceId
    }

    public var stamp: ClipboardStamp {
        ClipboardStamp(timestamp: timestamp, sourceDeviceId: sourceDeviceId, sha256: update.sha256)
    }
}
