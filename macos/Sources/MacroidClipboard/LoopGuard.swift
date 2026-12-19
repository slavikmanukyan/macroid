import Foundation
import MacroidProtocol

/// Suppresses only the echo of the snapshot most recently applied from the peer.
///
/// See `protocol/PROTOCOL.md` §6.2. Do **not** record outbound sends.
/// A distinct local change (different hash) clears suppression so A→B→A
/// re-copies are emitted.
public struct LoopGuard: Sendable {
    public private(set) var lastRemoteAppliedHash: String?

    public init() {}

    /// Call immediately **before** writing a remote snapshot to the pasteboard.
    public mutating func noteRemoteApply(_ sha256: String) {
        lastRemoteAppliedHash = sha256
    }

    public mutating func noteRemoteApply(snapshot: ClipboardSnapshot) {
        noteRemoteApply(snapshot.sha256)
    }

    /// `true` when this local snapshot should be sent to the peer.
    /// Clears suppression when the local hash differs from the last remote apply.
    public mutating func shouldEmitLocalChange(_ sha256: String) -> Bool {
        if sha256 == lastRemoteAppliedHash {
            return false
        }
        lastRemoteAppliedHash = nil
        return true
    }

    /// Local clipboard changed to an item we will not send (sensitive, excluded,
    /// oversize). Clears suppression so a later re-copy of an earlier string emits.
    public mutating func noteUnsyncedLocalChange() {
        lastRemoteAppliedHash = nil
    }
}
