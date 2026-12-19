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
public final class PasteboardController: ClipboardSyncing, ClipboardInboundApplying, ClipboardImageApplying, @unchecked Sendable {
    public static let defaultPollInterval: Duration = .milliseconds(250)

    public var onLocalChange: (@Sendable (ClipboardSnapshot) -> Void)? {
        get { withLock { onLocalChangeStorage } }
        set { withLock { onLocalChangeStorage = newValue } }
    }

    public var onLocalImageChange: (@Sendable (PreparedClipboardImage) -> Void)? {
        get { withLock { onLocalImageChangeStorage } }
        set { withLock { onLocalImageChangeStorage = newValue } }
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

    /// When `false`, images and HTML/RTF stay local; text sync continues.
    public var syncMedia: Bool {
        get { withLock { syncMediaStorage } }
        set { withLock { syncMediaStorage = newValue } }
    }

    public var maxImageBytes: Int {
        get { withLock { maxImageBytesStorage } }
        set { withLock { maxImageBytesStorage = newValue } }
    }

    public var maxImageDimension: Int {
        get { withLock { maxImageDimensionStorage } }
        set { withLock { maxImageDimensionStorage = newValue } }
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
    private var onLocalImageChangeStorage: (@Sendable (PreparedClipboardImage) -> Void)?
    private var excludedOriginAppsStorage: Set<String>
    private var syncSensitiveContentStorage = false
    private var syncMediaStorage = true
    private var maxImageBytesStorage = MacroidConstants.maxClipboardImageBytes
    private var maxImageDimensionStorage = MacroidConstants.maxClipboardImageDimension
    private let imageCodec: any ClipboardImagePreparing
    private var imageAssembler = ClipboardImageAssembler()
    private var loopGuard = LoopGuard()
    private var currentStampStorage: ClipboardStamp?
    private var lastChangeCount: Int = -1
    private var pollTask: Task<Void, Never>?
    /// Serializes watcher `poll()` with `stop()` so a cancelled loop cannot
    /// observe a pasteboard change that arrived after `stop()` returned.
    private let watchLock = NSRecursiveLock()
    private var watchingStorage = false
    /// Fallback LWW identity for `write(_:)` when the caller has no envelope stamp.
    private var remoteDeviceIdStorage: String

    public init(
        pasteboard: any PasteboardAccessing,
        localDeviceId: String,
        remoteDeviceId: String = "",
        pollInterval: Duration = PasteboardController.defaultPollInterval,
        originAppProvider: any OriginAppProviding = UnknownOriginAppProvider(),
        excludedOriginApps: Set<String> = ClipboardExclusions.passwordManagers,
        clock: @escaping @Sendable () -> Date = { Date() },
        imageCodec: any ClipboardImagePreparing = ClipboardImageCodec()
    ) {
        self.pasteboard = pasteboard
        self.localDeviceId = localDeviceId
        self.remoteDeviceIdStorage = remoteDeviceId
        self.pollInterval = pollInterval
        self.originAppProvider = originAppProvider
        self.excludedOriginAppsStorage = excludedOriginApps
        self.clock = clock
        self.imageCodec = imageCodec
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
        watchLock.lock()
        defer { watchLock.unlock() }
        guard pollTask == nil else { return }
        withLock { lastChangeCount = pasteboard.changeCount }
        watchingStorage = true

        let interval = pollInterval
        let task = Task { [weak self] in
            while !Task.isCancelled {
                guard let self else { break }
                self.watchLock.lock()
                let watching = self.watchingStorage
                if watching {
                    self.poll()
                }
                self.watchLock.unlock()
                if !watching { break }
                do {
                    try await Task.sleep(for: interval)
                } catch {
                    break
                }
            }
        }
        pollTask = task
    }

    public func stop() {
        watchLock.lock()
        watchingStorage = false
        let task = pollTask
        pollTask = nil
        watchLock.unlock()
        task?.cancel()
    }

    /// Inspect the pasteboard once. Exposed so tests can drive the watcher
    /// without waiting on the poll interval.
    public func poll() {
        enum LocalEmit {
            case text(ClipboardSnapshot)
            case image(PreparedClipboardImage)
        }
        let emit: LocalEmit? = withLock {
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

            // Prefer text when an app puts both a string and a preview image on
            // the pasteboard. Image-only copies still sync as clipboard.image.
            let text = pasteboard.string(forType: PasteboardTypes.utf8PlainText)
            if text == nil, syncMediaStorage, let prepared = currentImageLocked() {
                guard loopGuard.shouldEmitLocalChange(prepared.sha256) else {
                    return nil
                }
                currentStampStorage = ClipboardStamp(
                    timestamp: clock(),
                    sourceDeviceId: localDeviceId,
                    sha256: prepared.sha256
                )
                return .image(prepared)
            }

            guard let text else {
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
            return .text(snapshot)
        }
        switch emit {
        case .text(let snapshot):
            onLocalChange?(snapshot)
        case .image(let image):
            onLocalImageChange?(image)
        case nil:
            break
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

        do {
            if withLock({ syncMediaStorage }) {
                try update.validateInvariants()
            } else {
                try ClipboardUpdate(
                    mimeType: update.mimeType,
                    text: update.text,
                    sha256: update.sha256,
                    byteLength: update.byteLength,
                    originApp: update.originApp,
                    sensitive: update.sensitive
                ).validateInvariants()
            }
        } catch MacroidProtocolError.unsupportedMime {
            return .rejected(ClipboardRejectReason.unsupportedMime)
        } catch MacroidProtocolError.payloadTooLarge {
            return .rejected(ClipboardRejectReason.tooLarge)
        } catch MacroidProtocolError.byteLengthMismatch {
            return .rejected(ClipboardRejectReason.byteLengthMismatch)
        } catch {
            return .rejected(ClipboardRejectReason.hashMismatch)
        }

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
            if syncMediaStorage {
                if let html = update.html {
                    pasteboard.setString(html, forType: PasteboardTypes.html)
                }
                if let rtf = update.rtf {
                    pasteboard.setString(rtf, forType: PasteboardTypes.rtf)
                }
            }
            lastChangeCount = pasteboard.changeCount
        }
        return .applied
    }

    public func applyInboundImage(
        data: Data,
        mimeType: String,
        sha256: String,
        timestamp: Date,
        sourceDeviceId: String,
        sensitive: Bool?
    ) -> ClipboardApplyResult {
        guard mimeType == "image/png" || mimeType == "image/jpeg" else {
            return .rejected(ClipboardRejectReason.unsupportedMime)
        }
        guard ClipboardDigest.sha256(of: data) == sha256 else {
            return .rejected(ClipboardRejectReason.hashMismatch)
        }
        guard ClipboardImageCodec.detectMime(data) == mimeType else {
            return .rejected(ClipboardRejectReason.unsupportedMime)
        }
        let maxBytes = withLock { maxImageBytesStorage }
        guard data.count <= maxBytes, data.count <= MacroidConstants.maxClipboardImageBytes else {
            return .rejected(ClipboardRejectReason.tooLarge)
        }
        if sensitive == true {
            let allowed = withLock { syncSensitiveContentStorage }
            if !allowed {
                return .rejected(ClipboardRejectReason.sensitiveBlocked)
            }
        }
        if currentImageHashIgnoringSensitivity() == sha256 {
            return .duplicate
        }
        let stamp = ClipboardStamp(timestamp: timestamp, sourceDeviceId: sourceDeviceId, sha256: sha256)
        let decision: ClipboardLWWDecision = withLock {
            ClipboardLWW.decide(incoming: stamp, current: currentStampStorage)
        }
        switch decision {
        case .duplicate:
            return .duplicate
        case .stale:
            return .rejected(ClipboardRejectReason.stale)
        case .apply:
            break
        }
        let type = mimeType == "image/jpeg" ? PasteboardTypes.jpeg : PasteboardTypes.png
        withLock {
            loopGuard.noteRemoteApply(sha256)
            currentStampStorage = stamp
            pasteboard.clearContents()
            pasteboard.setData(data, forType: type)
            lastChangeCount = pasteboard.changeCount
        }
        return .applied
    }

    public func ingestImageChunk(
        _ image: ClipboardImage,
        timestamp: Date,
        sourceDeviceId: String
    ) -> (result: ClipboardApplyResult?, assembled: Data?) {
        do {
            let transfer = try withLock {
                try imageAssembler.ingest(image, timestamp: timestamp, sourceDeviceId: sourceDeviceId)
            }
            guard transfer.isComplete else {
                return (.applied, nil)
            }
            let data = try transfer.assembled()
            let result = applyInboundImage(
                data: data,
                mimeType: transfer.mimeType,
                sha256: transfer.sha256,
                timestamp: transfer.timestamp,
                sourceDeviceId: transfer.sourceDeviceId,
                sensitive: transfer.sensitive
            )
            return (result, data)
        } catch MacroidProtocolError.payloadTooLarge {
            return (.rejected(ClipboardRejectReason.tooLarge), nil)
        } catch MacroidProtocolError.unsupportedMime {
            return (.rejected(ClipboardRejectReason.unsupportedMime), nil)
        } catch MacroidProtocolError.byteLengthMismatch {
            return (.rejected(ClipboardRejectReason.byteLengthMismatch), nil)
        } catch {
            return (.rejected(ClipboardRejectReason.hashMismatch), nil)
        }
    }

    public func cancelImageTransfer(_ transferId: String) {
        if let uuid = LowercaseUUID(string: transferId) {
            withLock { imageAssembler.cancel(uuid) }
        }
    }

    public func currentAllowedImage() -> PreparedClipboardImage? {
        withLock {
            guard allowsMediaExportLocked() else { return nil }
            return currentImageLocked()
        }
    }

    public func currentRichRepresentations() -> (html: String?, rtf: String?) {
        withLock {
            guard syncMediaStorage, allowsMediaExportLocked() else { return (nil, nil) }
            return (
                pasteboard.string(forType: PasteboardTypes.html),
                pasteboard.string(forType: PasteboardTypes.rtf)
            )
        }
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

    /// Shared gate for image push and `clipboard.request` media reads.
    private func allowsMediaExportLocked() -> Bool {
        if SensitiveClipboard.isSensitive(typeIdentifiers: pasteboard.typeIdentifiers),
           !syncSensitiveContentStorage {
            return false
        }
        if let origin = originAppProvider.currentOriginApp(),
           excludedOriginAppsStorage.contains(origin) {
            return false
        }
        return true
    }

    private func currentImageLocked() -> PreparedClipboardImage? {
        guard syncMediaStorage else { return nil }
        guard allowsMediaExportLocked() else { return nil }
        let candidates: [(String, String)] = [
            (PasteboardTypes.png, "image/png"),
            (PasteboardTypes.jpeg, "image/jpeg"),
            (PasteboardTypes.tiff, "image/png")
        ]
        for (type, mime) in candidates {
            guard let data = pasteboard.data(forType: type), !data.isEmpty else { continue }
            if let prepared = imageCodec.prepare(
                data: data,
                mimeType: mime,
                maxBytes: maxImageBytesStorage,
                maxDimension: maxImageDimensionStorage
            ) {
                return prepared
            }
        }
        return nil
    }

    private func currentImageHashIgnoringSensitivity() -> String? {
        currentAllowedImage()?.sha256
            ?? pasteboard.data(forType: PasteboardTypes.png).map { ClipboardDigest.sha256(of: $0) }
            ?? pasteboard.data(forType: PasteboardTypes.jpeg).map { ClipboardDigest.sha256(of: $0) }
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

    private func withLock<T>(_ body: () throws -> T) rethrows -> T {
        lock.lock()
        defer { lock.unlock() }
        return try body()
    }
}
