import Foundation
import MacroidProtocol

/// In-memory SHA-256 ring used to break A→B→A clipboard loops.
///
/// See `protocol/PROTOCOL.md` §6.2. Call `remember` after a local write *and*
/// after an outbound send. Call `shouldEmit` before sending a local change.
public struct LoopGuard: Sendable {
    private var hashes: [String]
    private let capacity: Int

    public init(capacity: Int = 16) {
        self.hashes = []
        self.capacity = max(1, capacity)
    }

    public var recentHashes: [String] { hashes }

    /// `true` when this snapshot did not originate from a recent apply/send.
    public func shouldEmit(_ sha256: String) -> Bool {
        !hashes.contains(sha256)
    }

    public mutating func remember(_ sha256: String) {
        hashes.removeAll { $0 == sha256 }
        hashes.append(sha256)
        if hashes.count > capacity {
            hashes.removeFirst(hashes.count - capacity)
        }
    }

    public mutating func remember(snapshot: ClipboardSnapshot) {
        remember(snapshot.sha256)
    }
}
