import Foundation
@testable import MacroidApp
import MacroidClipboard
import MacroidDiscovery
import MacroidProtocol
import MacroidControl
import MacroidScreen
import MacroidTerminal
import MacroidTransport

final class InMemoryTokenStore: TokenStoring, @unchecked Sendable {
    private var tokens: [String: DeviceToken] = [:]
    private let lock = NSLock()

    func save(token: DeviceToken, for deviceId: String) throws {
        lock.lock()
        defer { lock.unlock() }
        tokens[deviceId] = token
    }

    func token(for deviceId: String) throws -> DeviceToken? {
        lock.lock()
        defer { lock.unlock() }
        return tokens[deviceId]
    }

    func delete(deviceId: String) throws {
        lock.lock()
        defer { lock.unlock() }
        tokens.removeValue(forKey: deviceId)
    }

    func allDeviceIds() throws -> [String] {
        lock.lock()
        defer { lock.unlock() }
        return tokens.keys.sorted()
    }
}

final class InMemorySettingsStore: SettingsStoring, @unchecked Sendable {
    private var settings: AppSettings
    private var deviceId: LowercaseUUID

    init(settings: AppSettings = .default, deviceId: LowercaseUUID = LowercaseUUID()) {
        self.settings = settings
        self.deviceId = deviceId
    }

    func load() -> AppSettings { settings }

    func save(_ settings: AppSettings) {
        self.settings = settings
    }

    func loadDeviceId() -> LowercaseUUID { deviceId }

    func saveDeviceId(_ id: LowercaseUUID) {
        deviceId = id
    }
}

final class InMemoryPeerMetadataStore: PeerMetadataStoring, @unchecked Sendable {
    private var peers: [PairedPeer] = []

    func load() -> [PairedPeer] { peers }

    func save(_ peers: [PairedPeer]) {
        self.peers = peers
    }
}

struct NoOpLaunchAtLoginController: LaunchAtLoginControlling {
    var isEnabled: Bool { false }
    func setEnabled(_ enabled: Bool) throws {}
}

struct StaticPasteboardReader: PasteboardReading {
    var text: String?
    func currentText() -> String? { text }
}

struct OnlineDiscovery: TailscaleDiscovering {
    func selfStatus() async throws -> TailscaleSelf {
        TailscaleSelf(
            hostname: "my-mac",
            dnsName: "my-mac.tailnet.ts.net",
            tailscaleIPs: ["100.64.0.10"],
            online: true
        )
    }

    func peers() async throws -> [TailscalePeer] { [] }
}

struct FailingDiscovery: TailscaleDiscovering {
    func selfStatus() async throws -> TailscaleSelf {
        throw DiscoveryError.tailscaleNotRunning
    }

    func peers() async throws -> [TailscalePeer] {
        throw DiscoveryError.tailscaleNotRunning
    }
}

final class MockClipboard: ClipboardSyncing, ClipboardInboundApplying, @unchecked Sendable {
    var onLocalChange: (@Sendable (ClipboardSnapshot) -> Void)?
    var excludedOriginApps: Set<String> = []
    var written: [ClipboardSnapshot] = []
    var localCopies: [String] = []
    var currentText: String?
    var applied: [InboundClipboard] = []

    func start() {}
    func stop() {}

    func write(_ snapshot: ClipboardSnapshot) throws {
        written.append(snapshot)
        currentText = snapshot.text
    }

    func writeLocalCopy(_ text: String) throws {
        localCopies.append(text)
        currentText = text
    }

    func applyInbound(_ inbound: InboundClipboard) -> ClipboardApplyResult {
        applied.append(inbound)
        currentText = inbound.update.text
        written.append(
            ClipboardSnapshot(
                text: inbound.update.text,
                sha256: inbound.update.sha256,
                byteLength: inbound.update.byteLength
            )
        )
        return .applied
    }

    func currentAllowedSnapshot() -> ClipboardSnapshot? {
        guard let currentText, !currentText.isEmpty else { return nil }
        return ClipboardDigest.snapshot(of: currentText)
    }
}

final class FakeScreenCapturer: ScreenCapturing, @unchecked Sendable {
    var granted: Bool
    var requestCalls = 0
    var captureCalls = 0
    var beginCalls = 0
    var endCalls = 0
    var failAfterCaptures: Int?
    var jpeg: Data

    init(granted: Bool, jpeg: Data = Data([0xFF, 0xD8, 0xFF, 0xD9])) {
        self.granted = granted
        self.jpeg = jpeg
    }

    func hasPermission() -> Bool { granted }

    func requestPermission() -> Bool {
        requestCalls += 1
        return granted
    }

    func beginCapture() {
        beginCalls += 1
    }

    func endCapture() {
        endCalls += 1
    }

    func captureJPEG(maxWidth: Int, maxHeight: Int, quality: Int) async throws -> CapturedScreenFrame {
        captureCalls += 1
        guard granted else { throw ScreenCaptureError.permissionDenied }
        if let failAfterCaptures, captureCalls > failAfterCaptures {
            throw ScreenCaptureError.encodeFailed
        }
        return CapturedScreenFrame(jpeg: jpeg, width: min(32, maxWidth), height: min(24, maxHeight))
    }
}

final class FakeInputInjector: InputInjecting, @unchecked Sendable {
    var granted: Bool
    var requestCalls = 0
    var pointerEvents: [ScreenPointer] = []
    var keyEvents: [ScreenKey] = []
    var releaseHeldButtonsCalls = 0
    var failNextInjection = false

    init(granted: Bool) {
        self.granted = granted
    }

    func hasPermission() -> Bool { granted }

    func requestPermission() -> Bool {
        requestCalls += 1
        return granted
    }

    func injectPointer(_ event: ScreenPointer) throws {
        if failNextInjection {
            failNextInjection = false
            throw InputInjectionError.injectionFailed
        }
        guard granted else { throw InputInjectionError.permissionDenied }
        pointerEvents.append(event)
    }

    func injectKey(_ event: ScreenKey) throws {
        if failNextInjection {
            failNextInjection = false
            throw InputInjectionError.injectionFailed
        }
        guard granted else { throw InputInjectionError.permissionDenied }
        keyEvents.append(event)
    }

    func releaseHeldButtons() {
        releaseHeldButtonsCalls += 1
    }
}

final class FakeShellRunner: ShellRunning, @unchecked Sendable {
    var runCalls = 0
    var stopCalls = 0
    var lastCommand: String?
    var stdout = "ok\n"
    var stderr = ""
    var exitCode: Int32 = 0
    var holdUntilStop = false
    private let lock = NSLock()
    private var stopped = false
    private var running = false

    var isRunning: Bool {
        lock.lock()
        defer { lock.unlock() }
        return running
    }

    func resetStop() {
        lock.lock()
        stopped = false
        lock.unlock()
    }

    var lastWorkingDirectory: String?
    var nextWorkingDirectory: String?

    func run(
        command: String,
        workingDirectory: String,
        onOutput: @escaping @Sendable (ShellStreamKind, String) async -> Void
    ) async throws -> ShellRunResult {
        lastWorkingDirectory = workingDirectory
        lock.lock()
        runCalls += 1
        lastCommand = command
        running = true
        let alreadyStopped = stopped
        lock.unlock()
        if alreadyStopped {
            lock.lock()
            running = false
            lock.unlock()
            return ShellRunResult(exitCode: exitCode, stopped: true, workingDirectory: workingDirectory)
        }
        if !stdout.isEmpty { await onOutput(.stdout, stdout) }
        if !stderr.isEmpty { await onOutput(.stderr, stderr) }
        if holdUntilStop {
            while true {
                lock.lock()
                let shouldStop = stopped
                lock.unlock()
                if shouldStop { break }
                try await Task.sleep(nanoseconds: 20_000_000)
            }
        }
        lock.lock()
        let wasStopped = stopped
        running = false
        lock.unlock()
        return ShellRunResult(
            exitCode: exitCode,
            stopped: wasStopped,
            workingDirectory: nextWorkingDirectory ?? workingDirectory
        )
    }

    func stop() {
        lock.lock()
        stopCalls += 1
        stopped = true
        running = false
        lock.unlock()
    }
}
