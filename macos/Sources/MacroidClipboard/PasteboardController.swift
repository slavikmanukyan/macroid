#if os(macOS)
import AppKit
import Foundation
import MacroidProtocol

/// NSPasteboard-backed stub. The owning agent should replace the polling
/// interval and origin-app detection with `NSPasteboard.changeCount` +
/// accessibility/bundle heuristics.
public final class PasteboardController: ClipboardSyncing, @unchecked Sendable {
    public var onLocalChange: (@Sendable (ClipboardSnapshot) -> Void)?
    public var excludedOriginApps: Set<String> = ClipboardExclusions.passwordManagers

    private var guardState = LoopGuard()
    private var timer: Timer?
    private var lastChangeCount: Int = -1
    private let pasteboard: NSPasteboard

    public init(pasteboard: NSPasteboard = .general) {
        self.pasteboard = pasteboard
    }

    public func start() {
        lastChangeCount = pasteboard.changeCount
        timer = Timer.scheduledTimer(withTimeInterval: 0.4, repeats: true) { [weak self] _ in
            self?.poll()
        }
    }

    public func stop() {
        timer?.invalidate()
        timer = nil
    }

    public func write(_ snapshot: ClipboardSnapshot) throws {
        let expected = ClipboardDigest.snapshot(of: snapshot.text)
        guard expected.byteLength == snapshot.byteLength else {
            throw MacroidProtocolError.byteLengthMismatch
        }
        guard expected.sha256 == snapshot.sha256 else {
            throw MacroidProtocolError.hashMismatch
        }
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        guardState.noteRemoteApply(snapshot: snapshot)
        pasteboard.clearContents()
        pasteboard.setString(snapshot.text, forType: .string)
        lastChangeCount = pasteboard.changeCount
    }

    private func poll() {
        let count = pasteboard.changeCount
        guard count != lastChangeCount else { return }
        lastChangeCount = count
        guard let text = pasteboard.string(forType: .string) else { return }
        let snapshot = ClipboardDigest.snapshot(of: text)
        // Do not remember local sends — only suppress the remote-apply echo.
        guard guardState.shouldEmitLocalChange(snapshot.sha256) else { return }
        onLocalChange?(snapshot)
    }
}
#endif
