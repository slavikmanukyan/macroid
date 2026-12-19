import Foundation
import MacroidProtocol

/// Observes the local pasteboard and emits snapshots that should be sent to the peer.
public protocol ClipboardWatching: AnyObject, Sendable {
    var onLocalChange: (@Sendable (ClipboardSnapshot) -> Void)? { get set }
    func start()
    func stop()
}

/// Writes an inbound snapshot to the local pasteboard.
public protocol ClipboardWriting: Sendable {
    func write(_ snapshot: ClipboardSnapshot) throws
}

/// Combined watcher/writer used by the macOS host agent.
public protocol ClipboardSyncing: ClipboardWatching, ClipboardWriting {
    /// Apps whose bundle IDs should never be synced (password managers, etc.).
    var excludedOriginApps: Set<String> { get set }
}

/// Default bundle IDs that SHOULD be excluded. Implementations copy this set;
/// users can extend it. These are public product IDs, not secrets.
public enum ClipboardExclusions: Sendable {
    public static let passwordManagers: Set<String> = [
        "com.1password.1password",
        "com.agilebits.onepassword7",
        "com.bitwarden.desktop",
        "com.lastpass.LastPass",
        "com.keepassx.keepassxc",
        "org.keepassxc.keepassxc"
    ]
}
