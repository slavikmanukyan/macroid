import Foundation

/// Stamp of the clipboard snapshot a peer currently treats as authoritative.
public struct ClipboardStamp: Equatable, Sendable {
    public var timestamp: Date
    public var sourceDeviceId: String
    public var sha256: String

    public init(timestamp: Date, sourceDeviceId: String, sha256: String) {
        self.timestamp = timestamp
        self.sourceDeviceId = sourceDeviceId
        self.sha256 = sha256
    }
}

public enum ClipboardLWWDecision: Equatable, Sendable {
    case apply
    case duplicate
    case stale
}

/// Last-writer-wins: later `timestamp` wins; equal timestamps use
/// lexicographically greater `sourceDeviceId`. See PROTOCOL.md §6.5.
public enum ClipboardLWW: Sendable {
    public static func decide(incoming: ClipboardStamp, current: ClipboardStamp?) -> ClipboardLWWDecision {
        guard let current else { return .apply }
        if incoming.sha256 == current.sha256 {
            return .duplicate
        }
        if incoming.timestamp > current.timestamp {
            return .apply
        }
        if incoming.timestamp < current.timestamp {
            return .stale
        }
        return incoming.sourceDeviceId > current.sourceDeviceId ? .apply : .stale
    }
}
