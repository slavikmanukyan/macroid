import Foundation
import MacroidProtocol

#if os(macOS)
import AppKit
#endif

/// NSPasteboard watcher/writer with SHA-256 loop suppression, sensitive-item
/// skipping, digest validation, a 1 MiB cap, and last-writer-wins.
///
/// Polls `changeCount` on a configurable interval (250 ms default) using Swift
/// Concurrency. Inject `PasteboardAccessing` so unit tests never touch
/// `NSPasteboard.general`.
public final class PasteboardController: ClipboardSyncing, ClipboardInboundApplying, @unchecked Sendable {
    public static let defaultPollInterval: Duration = .milliseconds(250)

    public var onLocalChange: (@Sendable (ClipboardSnapshot) -> Void)? {
        get { withLock { onLocalChangeStorage } }
        set { withLock { onLocalChangeStorage = newValue } }
    }

    public var excludedOriginApps: Set<String> {
        get { withLock { excludedOriginAppsStorage } }
        set { withLock { excludedOriginAppsStorage = newValue } }
    }

    /// When `false` (default), inbound updates with `sensitive == true` are rejected.
    public var syncSensitiveContent: Bool {
        get { withLock { syncSensitiveContentStorage } }
        set { withLock { syncSensitiveContentStorage = newValue } }
    }

    public var lastRemoteAppliedHash: String? {
        withLock { loopGuard.lastRemoteAppliedHash }
    }

    public var currentStamp: ClipboardStamp? {
        withLock { currentStampStorage }
    }

    public let localDeviceId: String
    public let pollInterval: Duration

    private let pasteboard: any PasteboardAccessing
    private let originAppProvider: any OriginAppProviding
    private let clock: @Sendable () -> Date
    private let lock = NSLock()

    private var onLocalChangeStorage: (@Sendable (ClipboardSnapshot) -> Void)?
    private var excludedOriginAppsStorage: Set<String>
    private var syncSensitiveContentStorage = false
    private var loopGuard = LoopGuard()
    private var currentStampStorage: ClipboardStamp?
    private var lastChangeCount: Int = -1
    private var pollTask: Task<Void, Never>?
    /// Fallback LWW identity for `write(_:)` when the caller has no envelope stamp.
    private var remoteDeviceIdStorage: String

    public init(
        pasteboard: any PasteboardAccessing,
        localDeviceId: String,
        remoteDeviceId: String = "",
        pollInterval: Duration = PasteboardController.defaultPollInterval,
        originAppProvider: any OriginAppProviding = UnknownOriginAppProvider(),
        excludedOriginApps: Set<String> = ClipboardExclusions.passwordManagers,
        clock: @escaping @Sendable () -> Date = { Date() }
    ) {
        self.pasteboard = pasteboard
        self.localDeviceId = localDeviceId
        self.remoteDeviceIdStorage = remoteDeviceId
        self.pollInterval = pollInterval
        self.originAppProvider = originAppProvider
        self.excludedOriginAppsStorage = excludedOriginApps
        self.clock = clock
    }

    #if os(macOS)
    public convenience init(
        pasteboard: NSPasteboard = .general,
        localDeviceId: String = "",
        remoteDeviceId: String = "",
        pollInterval: Duration = PasteboardController.defaultPollInterval
    ) {
        self.init(
            pasteboard: SystemPasteboard(pasteboard),
            localDeviceId: localDeviceId,
            remoteDeviceId: remoteDeviceId,
            pollInterval: pollInterval,
            originAppProvider: FrontmostAppOriginProvider()
        )
    }
    #endif

    deinit {
        stop()
    }

    public func setRemoteDeviceId(_ deviceId: String) {
        withLock { remoteDeviceIdStorage = deviceId }
    }

    public func start() {
        lock.lock()
        guard pollTask == nil else {
            lock.unlock()
            return
        }
        lastChangeCount = pasteboard.changeCount
        lock.unlock()

        let interval = pollInterval
        let task = Task { [weak self] in
            while !Task.isCancelled {
                self?.poll()
                do {
                    try await Task.sleep(for: interval)
                } catch {
                    break
                }
            }
        }

        lock.lock()
        if pollTask == nil {
            pollTask = task
            lock.unlock()
        } else {
            lock.unlock()
            task.cancel()
        }
    }

    public func stop() {
        let task: Task<Void, Never>? = withLock {
            let current = pollTask
            pollTask = nil
            return current
        }
        task?.cancel()
    }

    /// Inspect the pasteboard once. Exposed so tests can drive the watcher
    /// without waiting on the poll interval.
    public func poll() {
        let snapshot: ClipboardSnapshot? = withLock {
            let changeCount = pasteboard.changeCount
            guard changeCount != lastChangeCount else { return nil }
            lastChangeCount = changeCount

            // Type markers first — never read or cache concealed/transient bodies.
            if SensitiveClipboard.isSensitive(typeIdentifiers: pasteboard.typeIdentifiers) {
                loopGuard.noteUnsyncedLocalChange()
                return nil
            }

            if let origin = originAppProvider.currentOriginApp(),
               excludedOriginAppsStorage.contains(origin) {
                loopGuard.noteUnsyncedLocalChange()
                return nil
            }

            guard let text = pasteboard.string(forType: PasteboardTypes.utf8PlainText) else {
                // Non-text copies (images, files) still clear remote-apply suppression.
                loopGuard.noteUnsyncedLocalChange()
                return nil
            }

            let snapshot = ClipboardDigest.snapshot(of: text)
            guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
                loopGuard.noteUnsyncedLocalChange()
                return nil
            }

            guard loopGuard.shouldEmitLocalChange(snapshot.sha256) else {
                return nil
            }
            currentStampStorage = ClipboardStamp(
                timestamp: clock(),
                sourceDeviceId: localDeviceId,
                sha256: snapshot.sha256
            )
            return snapshot
        }
        if let snapshot {
            onLocalChange?(snapshot)
        }
    }

    public func write(_ snapshot: ClipboardSnapshot) throws {
        let remoteId = withLock { remoteDeviceIdStorage }
        let inbound = InboundClipboard(
            update: ClipboardUpdate(
                text: snapshot.text,
                sha256: snapshot.sha256,
                byteLength: snapshot.byteLength
            ),
            timestamp: clock(),
            sourceDeviceId: remoteId
        )
        let result = applyInbound(inbound)
        try throwIfValidationFailed(result)
    }

    /// LWW-aware write used when the envelope stamp is known.
    public func write(
        _ snapshot: ClipboardSnapshot,
        updatedAt: Date,
        sourceDeviceId: String
    ) throws {
        let inbound = InboundClipboard(
            update: ClipboardUpdate(
                text: snapshot.text,
                sha256: snapshot.sha256,
                byteLength: snapshot.byteLength
            ),
            timestamp: updatedAt,
            sourceDeviceId: sourceDeviceId
        )
        let result = applyInbound(inbound)
        try throwIfValidationFailed(result)
    }

    public func applyInbound(_ inbound: InboundClipboard) -> ClipboardApplyResult {
        let update = inbound.update

        guard update.mimeType == "text/plain" else {
            return .rejected(ClipboardRejectReason.unsupportedMime)
        }

        let computed = ClipboardDigest.snapshot(of: update.text)
        guard computed.byteLength == update.byteLength else {
            return .rejected(ClipboardRejectReason.byteLengthMismatch)
        }
        guard computed.sha256 == update.sha256 else {
            return .rejected(ClipboardRejectReason.hashMismatch)
        }
        guard computed.byteLength <= MacroidConstants.maxClipboardBytes else {
            return .rejected(ClipboardRejectReason.tooLarge)
        }
        guard update.byteLength <= MacroidConstants.maxClipboardBytes else {
            return .rejected(ClipboardRejectReason.tooLarge)
        }

        if update.sensitive == true {
            let allowed = withLock { syncSensitiveContentStorage }
            if !allowed {
                return .rejected(ClipboardRejectReason.sensitiveBlocked)
            }
        }

        if let currentText = currentPlainTextIgnoringSensitivity(),
           ClipboardDigest.sha256(of: currentText) == update.sha256 {
            return .duplicate
        }

        let decision: ClipboardLWWDecision = withLock {
            ClipboardLWW.decide(incoming: inbound.stamp, current: currentStampStorage)
        }
        switch decision {
        case .duplicate:
            return .duplicate
        case .stale:
            return .rejected(ClipboardRejectReason.stale)
        case .apply:
            break
        }

        // Record the hash *before* the OS watcher can observe the write.
        // Hold the same lock as `poll()` so a concurrent watcher cannot observe
        // the write before `lastChangeCount` is captured.
        withLock {
            loopGuard.noteRemoteApply(snapshot: computed)
            currentStampStorage = inbound.stamp
            pasteboard.clearContents()
            pasteboard.setString(update.text, forType: PasteboardTypes.utf8PlainText)
            lastChangeCount = pasteboard.changeCount
        }
        return .applied
    }

    /// Local user copy (history restore, etc.). Does not mark a remote apply.
    public func writeLocalCopy(_ text: String) throws {
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        withLock {
            loopGuard.noteUnsyncedLocalChange()
            pasteboard.clearContents()
            pasteboard.setString(text, forType: PasteboardTypes.utf8PlainText)
            // Leave lastChangeCount stale so the watcher treats this as a local copy.
        }
    }

    public func currentAllowedSnapshot() -> ClipboardSnapshot? {
        if SensitiveClipboard.isSensitive(typeIdentifiers: pasteboard.typeIdentifiers) {
            return nil
        }
        if let origin = originAppProvider.currentOriginApp(),
           excludedOriginApps.contains(origin) {
            return nil
        }
        guard let text = pasteboard.string(forType: PasteboardTypes.utf8PlainText) else {
            return nil
        }
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            return nil
        }
        return snapshot
    }

    private func currentPlainTextIgnoringSensitivity() -> String? {
        pasteboard.string(forType: PasteboardTypes.utf8PlainText)
    }

    private func throwIfValidationFailed(_ result: ClipboardApplyResult) throws {
        switch result.reason {
        case ClipboardRejectReason.hashMismatch:
            throw MacroidProtocolError.hashMismatch
        case ClipboardRejectReason.byteLengthMismatch:
            throw MacroidProtocolError.byteLengthMismatch
        case ClipboardRejectReason.tooLarge:
            throw MacroidProtocolError.payloadTooLarge
        case ClipboardRejectReason.unsupportedMime:
            throw MacroidProtocolError.unsupportedMime("unsupported")
        default:
            return
        }
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
