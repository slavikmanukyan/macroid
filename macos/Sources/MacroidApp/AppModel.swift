import AppKit
import Foundation
import MacroidActions
import MacroidClipboard
import MacroidControl
import MacroidDiscovery
import MacroidProtocol
import MacroidScreen
import MacroidTerminal
import MacroidTransport
import Observation
import UserNotifications

/// Coordinates discovery, clipboard watching, pairing UI, and persisted peers.
@MainActor
@Observable
final class AppModel {
    private(set) var status: SyncStatus = .waiting
    private(set) var pairedPeers: [PairedPeer] = []
    private(set) var history: [ClipboardHistoryEntry] = []
    private(set) var tailscaleSelf: TailscaleSelf?
    private(set) var discoveredPeers: [TailscalePeer] = []
    private(set) var pairingSession: PairingSession?
    /// True after the current pairing code has been invalidated, even if the
    /// session is kept on screen so the QR can dim and Regenerate stays available.
    private(set) var pairingSessionExpired = false
    /// User-facing explanation when a pairing code is invalidated or locked out.
    private(set) var pairingNotice: String?
    /// Non-nil while the host pairing rate limit is active.
    private(set) var pairingLockoutUntil: Date?
    /// Device name shown in the pairing window after a successful pair.
    private(set) var justPairedDeviceName: String?
    private(set) var lastError: String?
    private(set) var lastActionMessage: String?
    private(set) var isBusy = false
    private(set) var peerSessionActive = false
    private(set) var mediaProgress: Double?
    private(set) var mediaTransferLabel: String?
    private(set) var mediaTransferInbound = false
    private(set) var mediaBytesTransferred: Int?
    private(set) var mediaByteLength: Int?
    private(set) var pendingFileDrop: PendingFileDrop?
    private(set) var fileDropProgress: FileDropProgress?
    private(set) var lastReceivedFileName: String?
    private(set) var lastReceivedFileURL: URL?
    private(set) var lastDeliveredFileName: String?
    private(set) var fileHistory: [FileTransferHistoryEntry] = []
    private(set) var peerSupportsFileDrop = false
    private(set) var peerSupportsScreenView = false
    private(set) var screenRecordingGranted = false
    private(set) var screenStreamActive = false
    private(set) var screenViewStatusMessage: String?
    private(set) var allowScreenView = false
    private(set) var peerSupportsTerminal = false
    private(set) var terminalCommandRunning = false
    /// Local-only command text for the menu bar. Never logged.
    private(set) var terminalCommandText: String?
    private(set) var terminalStatusMessage: String?
    private(set) var peerSupportsScreenControl = false
    private(set) var accessibilityGranted = false
    private(set) var screenControlActive = false
    private(set) var screenControlStatusMessage: String?
    private(set) var allowScreenControl = false
    private(set) var peerSupportsFileBrowse = false
    private(set) var peerSupportsFileManage = false
    private(set) var phoneBrowsePath = ""
    private(set) var phoneFileEntries: [FileListEntry] = []
    private(set) var phoneFileTree: [PhoneFileNode] = PhoneFileTree.roots(listings: [:], supportsBrowse: false)
    private(set) var phoneBrowseError: String?
    private(set) var phoneBrowseLoading = false
    private var pendingPhonePullFilename: String?
    private var phoneListings: [String: [FileListEntry]] = [:]
    private var phoneListQueue: [String] = []
    private var phoneListInFlight: String?
    private var phonePullWaiters: [CheckedContinuation<URL?, Never>] = []

    var autoSync: Bool
    var serverPort: Int
    var launchAtLogin: Bool
    var showMirroredNotifications: Bool
    var portDraft: String
    var syncMedia: Bool
    var maxImageBytes: Int
    var maxImageDimension: Int
    private(set) var allowedActions: Set<String>
    private(set) var lastQuickActionMessage: String?
    var allowPhoneTerminal: Bool

    let deviceId: LowercaseUUID
    let deviceName: String

    @ObservationIgnored private let permissionGuide = PermissionGuide()
    private let discovery: any TailscaleDiscovering
    private let clipboard: (any ClipboardSyncing)?
    private var pairing: (any PairingService)?
    private var server: (any TailscaleBoundServer)?
    private var sender: (any SessionSending)?
    private let tokenStore: any TokenStoring
    private let hostTokenStore: (any TokenStore)?
    private let metadataStore: any PeerMetadataStoring
    private let settingsStore: any SettingsStoring
    private let launchAtLoginController: any LaunchAtLoginControlling
    private let pasteboardReader: any PasteboardReading
    private let hostBuilder: (any HostBuilding)?
    let fileDrop: FileDropEngine
    private let notificationMirror: NotificationMirrorController
    private let notificationPresenter: any MirroredNotificationPresenting
    private let fileDropNotificationPresenter: any FileDropNotificationPresenting
    private let fileDropCompletionDismissDelay: TimeInterval
    private(set) var peerCapabilities: Set<String> = Set(DeviceHello.v1Capabilities)
    private let actionExecutor: any ActionExecuting
    private let screenCapturer: any ScreenCapturing
    private let shellRunner: any ShellRunning
    private let inputInjector: any InputInjecting

    private var historyStore = ClipboardHistory()
    private var started = false
    private var startInFlight = false
    private var hostStartInFlight = false
    private var beginPairingInFlight = false
    private var refreshTask: Task<Void, Never>?
    private var pairingExpiryTask: Task<Void, Never>?
    private var sessionEventTask: Task<Void, Never>?
    private var pairingEventTask: Task<Void, Never>?
    private var liveHost: MacroidServer?
    private var boundHostAddress: String?
    private var advertisedHostName: String?
    private var outboundImageTransferId: LowercaseUUID?
    private var outboundImageCancelled = false
    private var lastReceivedDismissTask: Task<Void, Never>?
    private var screenStreamTask: Task<Void, Never>?
    private var screenStreamPeerId: LowercaseUUID?
    private var terminalTask: Task<Void, Never>?
    private var terminalCommandId: LowercaseUUID?
    private var terminalPeerId: LowercaseUUID?
    private var terminalSeq = 0
    private var terminalStopNotifyPeer = false
    private var terminalWorkingDirectory = FileManager.default.homeDirectoryForCurrentUser.path
    private var screenControlPeerId: LowercaseUUID?
    private var accessibilityControlPrompted = false
    private var lastPointerMoveAt: Date?
    private let pointerMoveMinInterval: TimeInterval = 0.030
    private var lastDeliveredDismissTask: Task<Void, Never>?
    private var pendingOutboundAck: (transferId: LowercaseUUID, filename: String)?
    private var outboundAckTimeoutTask: Task<Void, Never>?
    private var fileHistoryStore = FileTransferHistory.load()

    init(
        discovery: any TailscaleDiscovering,
        clipboard: (any ClipboardSyncing)?,
        pairing: (any PairingService)?,
        server: (any TailscaleBoundServer)?,
        tokenStore: any TokenStoring,
        metadataStore: any PeerMetadataStoring,
        settingsStore: any SettingsStoring,
        launchAtLogin: any LaunchAtLoginControlling,
        pasteboardReader: any PasteboardReading,
        sender: (any SessionSending)? = nil,
        hostBuilder: (any HostBuilding)? = nil,
        hostTokenStore: (any TokenStore)? = nil,
        fileDrop: FileDropEngine = FileDropEngine(),
        notificationPresenter: (any MirroredNotificationPresenting)? = nil,
        fileDropNotificationPresenter: (any FileDropNotificationPresenting)? = nil,
        fileDropCompletionDismissDelay: TimeInterval = 8,
        actionExecutor: any ActionExecuting = NativeActionExecutor(),
        screenCapturer: any ScreenCapturing = LiveScreenCapturer(),
        shellRunner: any ShellRunning = LiveShellRunner(),
        inputInjector: any InputInjecting = LiveInputInjector(),
        deviceName: String = Host.current().localizedName ?? "Mac"
    ) {
        self.discovery = discovery
        self.clipboard = clipboard
        self.pairing = pairing
        self.server = server
        self.sender = sender ?? (server as? any SessionSending)
        self.tokenStore = tokenStore
        self.metadataStore = metadataStore
        self.settingsStore = settingsStore
        self.launchAtLoginController = launchAtLogin
        self.pasteboardReader = pasteboardReader
        self.hostBuilder = hostBuilder
        self.fileDrop = fileDrop
        self.actionExecutor = actionExecutor
        self.screenCapturer = screenCapturer
        self.shellRunner = shellRunner
        self.inputInjector = inputInjector
        self.hostTokenStore = hostTokenStore ?? (server as? MacroidServer)?.tokenStore
        self.deviceName = deviceName
        self.deviceId = settingsStore.loadDeviceId()
        self.liveHost = server as? MacroidServer
        let presenter = notificationPresenter ?? NoOpMirroredNotificationPresenter()
        self.notificationPresenter = presenter
        self.notificationMirror = NotificationMirrorController(presenter: presenter)
        let fileDropPresenter = fileDropNotificationPresenter ?? NoOpFileDropNotificationPresenter()
        self.fileDropNotificationPresenter = fileDropPresenter
        self.fileDropCompletionDismissDelay = fileDropCompletionDismissDelay

        let settings = settingsStore.load()
        self.autoSync = settings.autoSync
        self.serverPort = settings.serverPort
        self.launchAtLogin = settings.launchAtLogin
        self.showMirroredNotifications = settings.showMirroredNotifications
        self.portDraft = String(settings.serverPort)
        self.syncMedia = settings.syncMedia
        self.maxImageBytes = settings.maxImageBytes
        self.maxImageDimension = settings.maxImageDimension
        self.allowedActions = Set(ActionAllowlist(granted: Set(settings.allowedActions)).sortedGranted)
        self.allowScreenView = settings.allowScreenView
        self.allowPhoneTerminal = settings.allowPhoneTerminal
        self.allowScreenControl = settings.allowScreenControl
        refreshTerminalStatusMessage()
        refreshAccessibilityPermission()
        applyClipboardMediaSettings()
        self.notificationMirror.showBannersEnabled = settings.showMirroredNotifications
        self.notificationMirror.sendDismiss = { [weak self] key, peerId in
            await self?.sendNotificationDismiss(key, to: peerId)
        }
        self.notificationMirror.sendAction = { [weak self] key, actionId, reply, peerId in
            await self?.sendNotificationAction(key: key, actionId: actionId, replyText: reply, to: peerId)
        }
        fileDropPresenter.onAccept = { [weak self] transferId in
            Task { @MainActor in
                await self?.handleFileDropNotificationAction(accept: true, transferId: transferId)
            }
        }
        fileDropPresenter.onDecline = { [weak self] transferId in
            Task { @MainActor in
                await self?.handleFileDropNotificationAction(accept: false, transferId: transferId)
            }
        }
        reloadPairedPeers()
        refreshScreenRecordingPermission()
        refreshAccessibilityPermission()
        recomputeStatus()
        fileHistory = fileHistoryStore.entries
    }

    var menuBarSymbol: String {
        if terminalCommandRunning {
            return "terminal.fill"
        }
        if screenControlActive {
            return "cursorarrow.click"
        }
        if screenStreamActive {
            return "eye.fill"
        }
        return status.menuBarSymbol(pendingFileDrop: pendingFileDrop != nil)
    }

    var activePeer: PairedPeer? { pairedPeers.first }

    var localMagicDNS: String? {
        guard let dns = tailscaleSelf?.dnsName else { return nil }
        let normalized = TailscaleAddresses.normalizedDNSName(dns)
        guard TailscaleHost.isMagicDNS(normalized) else { return nil }
        return normalized
    }

    /// Pairing host from live Tailscale status. `nil` when status is unavailable.
    var pairingHost: String? {
        if let magic = localMagicDNS {
            return magic
        }
        if let ip = tailscaleSelf?.tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) }) {
            return ip
        }
        if let ula = tailscaleSelf?.ipv6ULA {
            return ula
        }
        return nil
    }

    var tailscaleStatusLine: String {
        guard let selfStatus = tailscaleSelf else {
            return "Tailscale status unavailable"
        }
        if !selfStatus.online {
            return "Tailscale Offline"
        }
        let dns = TailscaleAddresses.normalizedDNSName(selfStatus.dnsName)
        if TailscaleHost.isMagicDNS(dns) {
            return dns
        }
        return selfStatus.hostname
    }

    func start() async {
        if startInFlight {
            while startInFlight {
                await Task.yield()
            }
        }
        guard !started else {
            await refreshTailscale()
            await ensureHostRunning()
            return
        }
        startInFlight = true
        started = true
        attachClipboardWatcher()
        await refreshTailscale()
        await ensureHostRunning()
        await registerInboundHandlers()
        startSessionEvents()
        startPairingEvents()
        startPeriodicRefresh()
        applyLaunchAtLoginPreference()
        await reloadPairedPeersFromHost()
        await requestNotificationAuthorizationIfNeeded()
        refreshScreenRecordingPermission()
        refreshAccessibilityPermission()
        startInFlight = false
    }

    func refreshTailscale() async {
        do {
            let selfStatus = try await discovery.selfStatus()
            tailscaleSelf = selfStatus
            discoveredPeers = (try? await discovery.peers()) ?? []
            lastError = nil
        } catch {
            tailscaleSelf = nil
            discoveredPeers = []
            lastError = Self.describeDiscovery(error)
        }
        reconcilePeerHosts()
        recomputeStatus()
        if started {
            await ensureHostRunning()
            await reloadPairedPeersFromHost()
        }
    }

    func setAutoSync(_ enabled: Bool) {
        autoSync = enabled
        persistSettings()
        if enabled {
            clipboard?.start()
        } else {
            clipboard?.stop()
        }
        recomputeStatus()
    }

    func setSyncMedia(_ enabled: Bool) {
        syncMedia = enabled
        persistSettings()
        applyClipboardMediaSettings()
        Task { await restartServer() }
    }

    func setMaxImageBytes(_ value: Int) {
        maxImageBytes = AppSettings.sanitizedImageBytes(value)
        persistSettings()
        applyClipboardMediaSettings()
    }

    func setMaxImageDimension(_ value: Int) {
        maxImageDimension = AppSettings.sanitizedImageDimension(value)
        persistSettings()
        applyClipboardMediaSettings()
    }

    func cancelMediaTransfer() {
        outboundImageCancelled = true
        if let transferId = outboundImageTransferId {
            Task { await sendImageCancel(transferId, reason: "user_cancelled") }
        }
        clearMediaProgress()
        lastActionMessage = "Media transfer cancelled."
    }

    func setShowMirroredNotifications(_ enabled: Bool) {
        showMirroredNotifications = enabled
        notificationMirror.showBannersEnabled = enabled
        persistSettings()
        if enabled {
            Task { await requestNotificationAuthorizationIfNeeded() }
        }
    }

    func openNotificationGuide() {
        guard Bundle.main.bundleURL.pathExtension == "app", Bundle.main.bundleIdentifier != nil else { return }
        permissionGuide.open(.notifications) {
            let settings = await UNUserNotificationCenter.current().notificationSettings()
            return settings.authorizationStatus == .authorized
        }
    }

    func setAllowScreenView(_ enabled: Bool) {
        allowScreenView = enabled
        persistSettings()
        refreshScreenRecordingPermission()
        if !enabled {
            Task {
                await stopScreenControl(notifyPeer: true)
                await stopScreenStream(notifyPeer: true)
            }
        }
    }

    func setAllowScreenControl(_ enabled: Bool) {
        allowScreenControl = enabled
        persistSettings()
        refreshAccessibilityPermission()
        if !enabled {
            accessibilityControlPrompted = false
            Task { await stopScreenControl(notifyPeer: true) }
        }
    }

    func requestAccessibilityPermission() {
        _ = inputInjector.requestPermission()
        refreshAccessibilityPermission()
        if !accessibilityGranted {
            permissionGuide.open(.accessibility) { [weak self] in
                self?.refreshAccessibilityPermission()
                return self?.accessibilityGranted == true
            }
        }
    }

    func stopScreenViewFromHost() {
        Task { await stopScreenStream(notifyPeer: true) }
    }

    func stopScreenControlFromHost() {
        Task { await stopScreenControl(notifyPeer: true) }
    }

    func stopTerminalFromHost() {
        Task { await stopTerminalCommand(TerminalStop(), notifyPeer: true) }
    }

    func notePeerCapabilities(_ capabilities: [String]) {
        peerCapabilities = Set(capabilities)
        notificationMirror.peerSupportsMirrorEnabled = peerCapabilities.contains(DeviceHello.notificationMirror)
        peerSupportsFileDrop = peerCapabilities.contains("file.drop")
        peerSupportsScreenView = peerCapabilities.contains(DeviceHello.screenView)
        peerSupportsTerminal = peerCapabilities.contains(DeviceHello.terminalShell)
        peerSupportsScreenControl = peerCapabilities.contains(DeviceHello.screenControl)
        if peerSupportsTerminal {
            Task { await self.publishTerminalIdleIfReady() }
        }
        peerSupportsFileBrowse = peerCapabilities.contains(DeviceHello.fileBrowse)
        peerSupportsFileManage = peerCapabilities.contains(DeviceHello.fileManage)
    }

    func handleInboundNotificationPost(_ post: NotificationPost, from peerId: LowercaseUUID? = nil) async {
        await notificationMirror.handlePost(post, from: peerId)
    }

    func handleInboundNotificationDismiss(_ dismiss: NotificationDismiss) async {
        await notificationMirror.handleRemoteDismiss(dismiss)
    }

    func handleMirroredBannerDismissed(_ key: String) async {
        await notificationMirror.handleLocalDismiss(key)
    }

    func handleMirroredBannerAction(key: String, actionId: String, replyText: String?) async {
        await notificationMirror.handleLocalAction(key: key, actionId: actionId, replyText: replyText)
    }

    func isActionAllowed(_ action: QuickAction) -> Bool {
        allowedActions.contains(action.rawValue)
    }

    func setActionAllowed(_ action: QuickAction, _ allowed: Bool) {
        var allowlist = ActionAllowlist(granted: allowedActions)
        allowlist.setAllowed(action, allowed)
        allowedActions = Set(allowlist.sortedGranted)
        persistSettings()
        lastQuickActionMessage = allowed
            ? "\(action.displayName) is allowed from the paired phone."
            : "\(action.displayName) is denied until you allow it."
    }

    func setLaunchAtLogin(_ enabled: Bool) {
        launchAtLogin = enabled
        persistSettings()
        do {
            try launchAtLoginController.setEnabled(enabled)
            lastError = nil
        } catch {
            lastError = "Launch at login could not be updated for this build."
        }
    }

    func applyPortDraft() async {
        let parsed = Int(portDraft.trimmingCharacters(in: .whitespacesAndNewlines)) ?? serverPort
        let sanitized = AppSettings.sanitizedPort(parsed)
        portDraft = String(sanitized)
        guard sanitized != serverPort else { return }
        serverPort = sanitized
        persistSettings()
        await restartServer()
    }

    func pushClipboardNow() async {
        guard status != .tailscaleOffline else {
            lastActionMessage = "Connect Tailscale before pushing the clipboard."
            return
        }
        if syncMedia, peerSupportsImage, let image = allowedClipboardImage() {
            do {
                try await sendClipboardImage(image)
                lastActionMessage = "Clipboard image pushed to the paired phone."
                lastError = nil
            } catch {
                lastActionMessage = "Clipboard image captured, but the phone is not connected."
            }
            return
        }
        guard let snapshot = allowedClipboardSnapshot() else {
            lastActionMessage = "The clipboard is empty or not allowed to sync."
            return
        }
        historyStore.record(snapshot: snapshot, direction: .manualPush)
        publishHistory()
        do {
            try await sendClipboardUpdate(snapshot)
            lastActionMessage = "Clipboard pushed to the paired phone."
            lastError = nil
        } catch {
            lastActionMessage = "Clipboard captured, but the phone is not connected."
        }
    }

    func copyHistoryItem(_ entry: ClipboardHistoryEntry) {
        do {
            try clipboard?.writeLocalCopy(entry.text)
            lastActionMessage = "Copied to the clipboard."
        } catch {
            lastError = "Could not write that history item to the clipboard."
        }
    }

    func clearHistory() {
        historyStore.clear()
        publishHistory()
        lastActionMessage = "History cleared."
    }

    func beginPairing() async {
        guard !beginPairingInFlight else { return }
        beginPairingInFlight = true
        isBusy = true
        defer {
            beginPairingInFlight = false
            isBusy = false
        }
        justPairedDeviceName = nil
        await refreshTailscale()
        guard let host = pairingHost else {
            clearPairingSession()
            lastError = lastError ?? "Tailscale status unavailable"
            return
        }
        if let liveHost, await liveHost.pairing.isRateLimited() {
            let retryAfter = await liveHost.pairing.retryAfterSeconds()
            pairingExpiryTask?.cancel()
            pairingExpiryTask = nil
            pairingLockoutUntil = Date().addingTimeInterval(TimeInterval(max(1, retryAfter)))
            pairingNotice = "Pairing is temporarily locked after too many failed attempts. Wait before trying a new code."
            pairingSessionExpired = pairingSession != nil
            lastError = nil
            return
        }
        do {
            if let pairing {
                let qr = try await pairing.beginPairing()
                pairingSession = PairingSupport.session(
                    from: qr,
                    deviceName: deviceName,
                    fallbackHost: host,
                    fallbackPort: serverPort
                )
            } else {
                pairingSession = PairingSupport.session(
                    host: host,
                    port: serverPort,
                    deviceId: deviceId,
                    deviceName: deviceName
                )
            }
            pairingSessionExpired = false
            pairingNotice = nil
            pairingLockoutUntil = nil
            lastError = nil
            schedulePairingExpiry()
        } catch {
            lastError = "Could not start pairing."
        }
    }

    func regeneratePairingCode() async {
        await beginPairing()
    }

    func cancelPairing() {
        pairingExpiryTask?.cancel()
        pairingExpiryTask = nil
        clearPairingSession()
        justPairedDeviceName = nil
        Task { await pairing?.invalidateActivePairing() }
    }

    func acknowledgePairingSuccess() {
        justPairedDeviceName = nil
    }

    /// Records a completed pairing. Transport calls this after `POST /v1/pair`.
    func noteSuccessfulPairing(
        deviceId: String,
        deviceName: String,
        token: DeviceToken,
        magicDNS: String?
    ) {
        do {
            try tokenStore.save(token: token, for: deviceId)
        } catch {
            lastError = "Paired, but the device token could not be stored in the Keychain."
            return
        }
        var peers = metadataStore.load().filter { $0.id != deviceId }
        peers.insert(
            PairedPeer(
                id: deviceId,
                deviceName: deviceName,
                magicDNS: magicDNS,
                pairedAt: Date()
            ),
            at: 0
        )
        metadataStore.save(peers)
        reloadPairedPeers()
        peerSessionActive = true
        clearPairingSession()
        recordPairingSuccess(deviceName: deviceName)
        recomputeStatus()
    }

    func unpair(_ peer: PairedPeer) async {
        isBusy = true
        defer { isBusy = false }
        await stopScreenControl(notifyPeer: false)
        await stopScreenStream(notifyPeer: false)
        await stopTerminalCommand(TerminalStop(), notifyPeer: false)
        resetTerminalWorkingDirectory()
        do {
            try await revokePairing(for: peer)
        } catch {
            lastError = "Could not revoke pairing for \(peer.deviceName)."
            return
        }
        let remaining = metadataStore.load().filter { $0.id != peer.id }
        metadataStore.save(remaining)
        reloadPairedPeers()
        if pairedPeers.isEmpty {
            peerSessionActive = false
        }
        justPairedDeviceName = nil
        recomputeStatus()
        lastError = nil
        lastActionMessage = "Unpaired \(peer.deviceName)."
    }

    func markPeerSessionActive(_ active: Bool) {
        peerSessionActive = active
        recomputeStatus()
    }

    func handleLocalClipboardChange(_ snapshot: ClipboardSnapshot) {
        historyStore.record(snapshot: snapshot, direction: .local)
        publishHistory()
        guard autoSync else { return }
        Task { try? await sendClipboardUpdate(snapshot) }
    }

    func handleLocalImageChange(_ image: PreparedClipboardImage) {
        historyStore.record(
            text: "[image] \(image.mimeType) \(image.width)×\(image.height)",
            sha256: image.sha256,
            byteLength: image.data.count,
            originApp: nil,
            sensitive: false,
            direction: .local
        )
        publishHistory()
        guard autoSync, syncMedia, peerSupportsImage else { return }
        Task { try? await sendClipboardImage(image) }
    }

    func handleInboundClipboard(
        _ update: ClipboardUpdate,
        envelopeId: LowercaseUUID,
        timestamp: Date,
        sourceDeviceId: String
    ) {
        let inbound = InboundClipboard(
            update: update,
            timestamp: timestamp,
            sourceDeviceId: sourceDeviceId
        )
        let result: ClipboardApplyResult
        if let applying = clipboard as? any ClipboardInboundApplying {
            result = applying.applyInbound(inbound)
        } else {
            do {
                try update.validateInvariants()
                let snapshot = ClipboardSnapshot(
                    text: update.text,
                    sha256: update.sha256,
                    byteLength: update.byteLength
                )
                try clipboard?.write(snapshot)
                result = .applied
            } catch {
                result = .rejected(ClipboardRejectReason.hashMismatch)
            }
        }

        if result.status == .applied {
            historyStore.record(
                snapshot: ClipboardSnapshot(
                    text: update.text,
                    sha256: update.sha256,
                    byteLength: update.byteLength
                ),
                originApp: update.originApp,
                sensitive: false,
                direction: .remote
            )
            publishHistory()
            peerSessionActive = true
            recomputeStatus()
        } else if result.status == .rejected {
            lastError = "Inbound clipboard update was rejected."
        }

        Task {
            await sendClipboardAck(result, messageId: envelopeId, to: sourceDeviceId)
        }
    }

    /// Revokes the peer token. When the host is running this also closes the
    /// live WebSocket with `4401`. When the host is down, the Keychain entry
    /// is deleted directly so a later server start cannot resurrect the pairing.
    private func revokePairing(for peer: PairedPeer) async throws {
        if liveHost != nil {
            guard let deviceUUID = LowercaseUUID(string: peer.id) else {
                throw TransportError.unauthorized
            }
            let store = hostTokenStore ?? liveHost?.tokenStore
            if let device = try await store?.device(id: deviceUUID) {
                guard let pairing else {
                    throw TransportError.unauthorized
                }
                try await pairing.revoke(token: DeviceToken(device.token))
            } else if let store {
                try await store.revoke(deviceId: deviceUUID)
            } else {
                throw TransportError.unauthorized
            }
            return
        }

        if let hostTokenStore {
            guard let deviceUUID = LowercaseUUID(string: peer.id) else {
                throw TransportError.unauthorized
            }
            try await hostTokenStore.revoke(deviceId: deviceUUID)
            return
        }

        if let token = try tokenStore.token(for: peer.id) {
            try await pairing?.revoke(token: token)
        }
        try tokenStore.delete(deviceId: peer.id)
    }

    private func allowedClipboardSnapshot() -> ClipboardSnapshot? {
        if let applying = clipboard as? any ClipboardInboundApplying {
            return applying.currentAllowedSnapshot()
        }
        guard let text = pasteboardReader.currentText(), !text.isEmpty else {
            return nil
        }
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            return nil
        }
        return snapshot
    }

    private func attachClipboardWatcher() {
        clipboard?.onLocalChange = { [weak self] snapshot in
            Task { @MainActor in
                self?.handleLocalClipboardChange(snapshot)
            }
        }
        if let controller = clipboard as? PasteboardController {
            controller.onLocalImageChange = { [weak self] image in
                Task { @MainActor in
                    self?.handleLocalImageChange(image)
                }
            }
        }
        if autoSync {
            clipboard?.start()
        }
    }

    private func registerInboundHandlers() async {
        guard let router = server?.router else { return }
        await router.register(
            NamespaceHandler(namespace: "clipboard") { [weak self] envelope in
                await self?.dispatchClipboard(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "device") { [weak self] envelope in
                await self?.dispatchDevice(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "notification") { [weak self] envelope in
                await self?.dispatchNotification(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "file") { [weak self] envelope in
                await self?.dispatchFileDrop(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "action") { [weak self] envelope in
                await self?.dispatchAction(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "screen") { [weak self] envelope in
                await self?.dispatchScreen(envelope)
            }
        )
        await router.register(
            NamespaceHandler(namespace: "terminal") { [weak self] envelope in
                await self?.dispatchTerminal(envelope)
            }
        )
    }

    private func dispatchNotification(_ envelope: AnyEnvelope) async {
        switch envelope.type {
        case .notificationPost:
            guard let post = try? EnvelopePayload.decode(NotificationPost.self, from: envelope) else {
                return
            }
            await handleInboundNotificationPost(post, from: envelope.sourceDeviceId)
        case .notificationDismiss:
            guard let dismiss = try? EnvelopePayload.decode(NotificationDismiss.self, from: envelope) else {
                return
            }
            await handleInboundNotificationDismiss(dismiss)
        default:
            return
        }
    }

    private func dispatchAction(_ envelope: AnyEnvelope) async {
        guard envelope.type == .actionInvoke else { return }
        let result: ActionResult
        if let invoke = try? EnvelopePayload.decode(ActionInvoke.self, from: envelope) {
            result = currentDispatcher().handle(invoke, messageId: envelope.id)
        } else {
            result = currentDispatcher().invalidPayload(messageId: envelope.id)
        }
        lastQuickActionMessage = Self.describe(result)
        await sendActionResult(result, to: envelope.sourceDeviceId.description)
    }

    private func currentDispatcher() -> ActionDispatcher {
        ActionDispatcher(
            allowlist: ActionAllowlist(granted: allowedActions),
            executor: actionExecutor
        )
    }

    private func sendActionResult(_ result: ActionResult, to sourceDeviceId: String) async {
        guard let sender else { return }
        do {
            let envelope = AnyEnvelope(
                type: .actionResult,
                sourceDeviceId: deviceId,
                payload: try EnvelopePayload.encode(result)
            )
            if let peer = LowercaseUUID(string: sourceDeviceId) {
                try await sender.send(envelope, to: peer)
            } else {
                try await sender.send(envelope)
            }
        } catch {
            lastError = "Could not send the quick-action result to the phone."
        }
    }

    private static func describe(_ result: ActionResult) -> String {
        let name = QuickAction(rawValue: result.action)?.displayName ?? result.action
        switch result.status {
        case .ok:
            return "\(name) succeeded."
        case .denied:
            return "\(name) was denied. Allow it in Settings to run remote actions."
        case .unsupported:
            return "\(name) is not a supported quick action."
        case .invalidArgument:
            return "\(name) was rejected because the request was invalid."
        case .failed:
            return "\(name) failed on this Mac."
        }
    }

    private func dispatchClipboard(_ envelope: AnyEnvelope) async {
        switch envelope.type {
        case .clipboardUpdate:
            guard let update = try? EnvelopePayload.decode(ClipboardUpdate.self, from: envelope) else {
                await sendClipboardAck(
                    .rejected(ClipboardRejectReason.hashMismatch),
                    messageId: envelope.id,
                    to: envelope.sourceDeviceId.description
                )
                return
            }
            handleInboundClipboard(
                update,
                envelopeId: envelope.id,
                timestamp: envelope.timestamp,
                sourceDeviceId: envelope.sourceDeviceId.description
            )
        case .clipboardRequest:
            if syncMedia, peerSupportsImage, let image = allowedClipboardImage() {
                try? await sendClipboardImage(image)
            } else if let snapshot = allowedClipboardSnapshot() {
                try? await sendClipboardUpdate(snapshot)
            }
        case .clipboardImage:
            await handleInboundImage(envelope)
        case .clipboardImageCancel:
            if let cancel = try? EnvelopePayload.decode(ClipboardImageCancel.self, from: envelope) {
                (clipboard as? any ClipboardImageApplying)?.cancelImageTransfer(cancel.transferId.description)
                clearMediaProgress()
            }
        default:
            return
        }
    }

    private func dispatchDevice(_ envelope: AnyEnvelope) async {
        guard envelope.type == .deviceHello else { return }
        guard let hello = try? EnvelopePayload.decode(DeviceHello.self, from: envelope) else {
            return
        }
        peerSessionActive = true
        let celebratingPairing = hasActiveUnexpiredPairingSession
        if celebratingPairing {
            clearPairingSession()
        }
        notePeerCapabilities(hello.capabilities)
        if let index = pairedPeers.firstIndex(where: { $0.id == hello.deviceId.description }) {
            var peers = pairedPeers
            peers[index].deviceName = hello.deviceName
            metadataStore.save(peers)
            pairedPeers = peers
        } else {
            await reloadPairedPeersFromHost()
            if pairedPeers.firstIndex(where: { $0.id == hello.deviceId.description }) == nil {
                var peers = metadataStore.load().filter { $0.id != hello.deviceId.description }
                peers.insert(
                    PairedPeer(
                        id: hello.deviceId.description,
                        deviceName: hello.deviceName,
                        magicDNS: nil,
                        pairedAt: Date()
                    ),
                    at: 0
                )
                metadataStore.save(peers)
                pairedPeers = peers
            }
        }
        if celebratingPairing {
            recordPairingSuccess(deviceName: hello.deviceName)
        }
        recomputeStatus()
    }

    private func sendClipboardUpdate(_ snapshot: ClipboardSnapshot) async throws {
        guard let sender else {
            throw TransportError.unauthorized
        }
        var html: String?
        var rtf: String?
        if syncMedia, peerSupportsHTML, let controller = clipboard as? PasteboardController {
            let rich = controller.currentRichRepresentations()
            html = rich.html.flatMap { value in
                ClipboardDigest.snapshot(of: value).byteLength <= MacroidConstants.maxClipboardHtmlBytes ? value : nil
            }
            rtf = rich.rtf.flatMap { value in
                ClipboardDigest.snapshot(of: value).byteLength <= MacroidConstants.maxClipboardHtmlBytes ? value : nil
            }
        }
        let update = try ClipboardUpdate.utf8Text(snapshot.text, html: html, rtf: rtf)
        let envelope = AnyEnvelope(
            type: .clipboardUpdate,
            sourceDeviceId: deviceId,
            payload: try EnvelopePayload.encode(update)
        )
        try await sender.send(envelope)
    }

    private var peerSupportsImage: Bool {
        ClipboardCapabilities.imageEnabled(local: localCapabilities, peer: Array(peerCapabilities))
    }

    private var peerSupportsHTML: Bool {
        ClipboardCapabilities.htmlEnabled(local: localCapabilities, peer: Array(peerCapabilities))
    }

    private var localCapabilities: [String] {
        syncMedia ? DeviceHello.v11Capabilities : DeviceHello.v1Capabilities
    }

    private func allowedClipboardImage() -> PreparedClipboardImage? {
        (clipboard as? any ClipboardImageApplying)?.currentAllowedImage()
    }

    private func sendClipboardImage(_ image: PreparedClipboardImage) async throws {
        guard let sender else { throw TransportError.unauthorized }
        let chunks = try ClipboardImageChunks.split(
            data: image.data,
            mimeType: image.mimeType,
            width: image.width,
            height: image.height
        )
        outboundImageCancelled = false
        outboundImageTransferId = chunks.first?.transferId
        mediaTransferLabel = "Sending image"
        mediaTransferInbound = false
        mediaByteLength = image.data.count
        mediaBytesTransferred = 0
        mediaProgress = 0
        var sentBytes = 0
        for (index, chunk) in chunks.enumerated() {
            if outboundImageCancelled {
                if let transferId = outboundImageTransferId {
                    await sendImageCancel(transferId, reason: "user_cancelled")
                }
                clearMediaProgress()
                return
            }
            let envelope = AnyEnvelope(
                type: .clipboardImage,
                sourceDeviceId: deviceId,
                payload: try EnvelopePayload.encode(chunk)
            )
            try await sender.send(envelope)
            sentBytes += chunk.chunkByteLength
            mediaBytesTransferred = sentBytes
            mediaProgress = Double(index + 1) / Double(chunks.count)
        }
        clearMediaProgress()
        outboundImageTransferId = nil
        historyStore.record(
            text: "[image] \(image.mimeType) \(image.width)×\(image.height)",
            sha256: image.sha256,
            byteLength: image.data.count,
            originApp: nil,
            sensitive: false,
            direction: .manualPush
        )
        publishHistory()
    }

    private func sendImageCancel(_ transferId: LowercaseUUID, reason: String) async {
        guard let sender else { return }
        let payload = ClipboardImageCancel(transferId: transferId, reason: reason)
        guard let encoded = try? EnvelopePayload.encode(payload) else { return }
        let envelope = AnyEnvelope(
            type: .clipboardImageCancel,
            sourceDeviceId: deviceId,
            payload: encoded
        )
        try? await sender.send(envelope)
    }

    private func handleInboundImage(_ envelope: AnyEnvelope) async {
        guard syncMedia, peerSupportsImage else {
            await sendClipboardAck(
                .rejected(ClipboardRejectReason.unsupportedMime),
                messageId: envelope.id,
                to: envelope.sourceDeviceId.description
            )
            return
        }
        guard let image = try? EnvelopePayload.decode(ClipboardImage.self, from: envelope) else {
            await sendClipboardAck(
                .rejected(ClipboardRejectReason.hashMismatch),
                messageId: envelope.id,
                to: envelope.sourceDeviceId.description
            )
            return
        }
        mediaTransferLabel = "Receiving image"
        mediaTransferInbound = true
        mediaByteLength = image.byteLength
        mediaBytesTransferred = min(image.byteLength, (image.chunkIndex + 1) * max(image.chunkByteLength, 1))
        mediaProgress = Double(image.chunkIndex + 1) / Double(max(image.chunkCount, 1))
        let outcome: (result: ClipboardApplyResult?, assembled: Data?)
        if let controller = clipboard as? PasteboardController {
            outcome = controller.ingestImageChunk(
                image,
                timestamp: envelope.timestamp,
                sourceDeviceId: envelope.sourceDeviceId.description
            )
        } else {
            outcome = (.rejected(ClipboardRejectReason.unsupportedMime), nil)
        }
        if let result = outcome.result {
            if result.status == .applied, outcome.assembled != nil {
                historyStore.record(
                    text: "[image] \(image.mimeType) \(image.width)×\(image.height)",
                    sha256: image.sha256,
                    byteLength: image.byteLength,
                    originApp: image.originApp,
                    sensitive: false,
                    direction: .remote
                )
                publishHistory()
                clearMediaProgress()
            } else if result.status == .rejected {
                lastError = "Inbound clipboard image was rejected."
                clearMediaProgress()
            }
            await sendClipboardAck(result, messageId: envelope.id, to: envelope.sourceDeviceId.description)
        }
    }

    private func sendNotificationDismiss(_ key: String, to peerId: LowercaseUUID?) async {
        guard let sender, let peerId else { return }
        do {
            let envelope = AnyEnvelope(
                type: .notificationDismiss,
                sourceDeviceId: deviceId,
                payload: try EnvelopePayload.encode(NotificationDismiss(key: key))
            )
            try await sender.send(envelope, to: peerId)
        } catch {
            // Best-effort: the phone may already have dismissed the notification.
        }
    }

    private func sendNotificationAction(
        key: String,
        actionId: String,
        replyText: String?,
        to peerId: LowercaseUUID?
    ) async {
        guard let sender, let peerId else { return }
        do {
            let cappedReply = replyText.map { String($0.prefix(MacroidConstants.maxNotificationTextChars)) }
            let envelope = AnyEnvelope(
                type: .notificationAction,
                sourceDeviceId: deviceId,
                payload: try EnvelopePayload.encode(
                    NotificationActionInvoke(key: key, actionId: actionId, replyText: cappedReply)
                )
            )
            try await sender.send(envelope, to: peerId)
        } catch {
            // Best-effort action delivery.
        }
    }

    private func sendClipboardAck(
        _ result: ClipboardApplyResult,
        messageId: LowercaseUUID,
        to sourceDeviceId: String
    ) async {
        guard let sender else { return }
        do {
            let ack = result.ack(messageId: messageId)
            let envelope = AnyEnvelope(
                type: .clipboardAck,
                sourceDeviceId: deviceId,
                payload: try EnvelopePayload.encode(ack)
            )
            if let peer = LowercaseUUID(string: sourceDeviceId) {
                try await sender.send(envelope, to: peer)
            } else {
                try await sender.send(envelope)
            }
        } catch {
            // Missing acks are not retried in v1.
        }
    }

    private func ensureHostRunning() async {
        if hostStartInFlight {
            while hostStartInFlight {
                await Task.yield()
            }
            return
        }
        hostStartInFlight = true
        defer { hostStartInFlight = false }
        if hostBuilder == nil {
            await startServerIfPossible()
            return
        }
        guard let selfStatus = tailscaleSelf, selfStatus.online,
              let bindAddress = selfStatus.bindAddress ?? (hostBuilder is LoopbackHostBuilder ? "127.0.0.1" : nil),
              let advertised = pairingHost ?? (hostBuilder is LoopbackHostBuilder ? "my-mac.tailnet.ts.net" : nil)
        else {
            return
        }

        if liveHost != nil,
           boundHostAddress == bindAddress,
           advertisedHostName == advertised,
           server != nil {
            await startServerIfPossible()
            return
        }

        if let liveHost {
            try? await liveHost.stop()
        }

        do {
            let identity = HostIdentity(
                deviceId: deviceId,
                deviceName: deviceName,
                appVersion: Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String ?? "0.1.1",
                capabilities: localCapabilities
            )
            let host = try hostBuilder?.makeHost(
                bindAddress: bindAddress,
                advertisedHost: advertised,
                port: serverPort,
                identity: identity
            )
            liveHost = host
            server = host
            pairing = host
            sender = host
            boundHostAddress = bindAddress
            advertisedHostName = advertised
            await registerInboundHandlers()
            startSessionEvents()
            startPairingEvents()
            await startServerIfPossible()
        } catch {
            lastError = "The Tailscale host server could not start."
        }
    }

    private func startServerIfPossible() async {
        guard let server else { return }
        do {
            try await server.start()
            if lastError == "The Tailscale host server could not start." {
                lastError = nil
            }
        } catch {
            lastError = "The Tailscale host server could not start."
        }
    }

    private func restartServer() async {
        if let host = liveHost {
            try? await host.stop()
            liveHost = nil
            server = nil
            pairing = hostBuilder == nil ? pairing : nil
            sender = hostBuilder == nil ? sender : nil
            boundHostAddress = nil
            advertisedHostName = nil
        } else if let server {
            try? await server.stop()
        }
        await ensureHostRunning()
    }

    private func startSessionEvents() {
        sessionEventTask?.cancel()
        guard let liveHost else { return }
        sessionEventTask = Task { [weak self] in
            let stream = await liveHost.sessionEvents()
            for await event in stream {
                await self?.handleSessionEvent(event)
            }
        }
    }

    private func startPairingEvents() {
        pairingEventTask?.cancel()
        guard let liveHost else { return }
        pairingEventTask = Task { [weak self] in
            let stream = await liveHost.pairingEvents()
            for await event in stream {
                self?.handlePairingEvent(event)
            }
        }
    }

    func handlePairingEvent(_ event: PairingEvent) {
        pairingExpiryTask?.cancel()
        pairingExpiryTask = nil
        if pairingSession != nil {
            pairingSessionExpired = true
        }
        switch event {
        case .codeInvalidated(let reason):
            switch reason {
            case .alreadyPaired:
                pairingNotice = "This phone is already paired. Unpair it in Settings first, then regenerate a code."
            case .invalidCode:
                pairingNotice = "Pairing code was invalidated after a failed attempt. Regenerate a new code."
            case .invalidPayload:
                pairingNotice = "Pairing code was invalidated after an invalid request. Regenerate a new code."
            case .rateLimited:
                pairingNotice = "Pairing is temporarily locked after too many failed attempts. Wait before trying a new code."
            }
        case .rateLimited(let retryAfterSeconds):
            pairingLockoutUntil = Date().addingTimeInterval(TimeInterval(max(1, retryAfterSeconds)))
            pairingNotice = "Pairing is temporarily locked after too many failed attempts. Wait before trying a new code."
        }
    }

    func handleSessionEvent(_ event: SessionEvent) async {
        switch event {
        case .connected, .reconnected:
            peerSessionActive = true
            let celebratingPairing = hasActiveUnexpiredPairingSession
            if celebratingPairing {
                clearPairingSession()
            }
            await reloadPairedPeersFromHost()
            if celebratingPairing {
                recordPairingSuccess(deviceName: pairedPeers.first?.deviceName ?? "Android phone")
            }
            await resumeOutboundFileDropIfNeeded()
            await publishTerminalIdleIfReady()
        case .disconnected:
            peerSessionActive = false
            await stopScreenControl(notifyPeer: false)
            await stopScreenStream(notifyPeer: false)
            await stopTerminalCommand(TerminalStop(), notifyPeer: false)
            resetTerminalWorkingDirectory()
            fileDrop.pauseInboundOnDisconnect()
            let dismissedTransferId = pendingFileDrop?.offer.transferId.description
            pendingFileDrop = nil
            fileDropProgress = fileDrop.outboundProgress
            if let dismissedTransferId {
                await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: dismissedTransferId)
            }
        }
        recomputeStatus()
    }

    private func startPeriodicRefresh() {
        refreshTask?.cancel()
        refreshTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 15_000_000_000)
                await self?.refreshTailscale()
            }
        }
    }

    private func schedulePairingExpiry() {
        pairingExpiryTask?.cancel()
        guard let session = pairingSession else { return }
        let delay = max(0, session.expiresAt.timeIntervalSinceNow)
        pairingExpiryTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: UInt64(delay * 1_000_000_000))
            guard !Task.isCancelled else { return }
            await self?.expirePairingSession()
        }
    }

    func expirePairingSession() async {
        // Keep the expired session so the pairing window can dim the QR and
        // promote Regenerate Code instead of dropping back to a blank state.
        pairingSessionExpired = pairingSession != nil
        lastActionMessage = "Pairing code expired. Generate a new one."
        await pairing?.invalidateActivePairing()
    }

    /// Notification permission is requested only after a phone is paired, or
    /// when mirroring is turned on while already paired. First launch stays quiet.
    func requestNotificationAuthorizationIfNeeded() async {
        guard showMirroredNotifications, !pairedPeers.isEmpty else { return }
        await notificationPresenter.requestAuthorization()
    }

    /// True only while a pairing code is still valid. An expired session stays
    /// on screen for regenerate, but must not count as a successful pair.
    private var hasActiveUnexpiredPairingSession: Bool {
        pairingSession != nil
            && !pairingSessionExpired
            && !(pairingSession?.isExpired(at: Date()) ?? true)
    }

    private func clearPairingSession() {
        pairingSession = nil
        pairingSessionExpired = false
        pairingNotice = nil
        pairingLockoutUntil = nil
    }

    private func recordPairingSuccess(deviceName: String) {
        justPairedDeviceName = deviceName
        Task { await requestNotificationAuthorizationIfNeeded() }
    }

    private func reloadPairedPeers() {
        let metadata = metadataStore.load()
        let tokenIds = Set((try? tokenStore.allDeviceIds()) ?? [])
        if tokenIds.isEmpty {
            pairedPeers = metadata
        } else {
            let known = metadata.filter { tokenIds.contains($0.id) }
            let missing = tokenIds.subtracting(Set(known.map(\.id))).map { id in
                PairedPeer(id: id, deviceName: "Paired device", magicDNS: nil, pairedAt: Date())
            }
            pairedPeers = known + missing
        }
        if sender == nil, !pairedPeers.isEmpty, tailscaleSelf?.online == true, autoSync {
            peerSessionActive = true
        }
    }

    private func reloadPairedPeersFromHost() async {
        guard let pairing else {
            reloadPairedPeers()
            return
        }
        let devices = await pairing.pairedDevices()
        guard !devices.isEmpty else {
            reloadPairedPeers()
            return
        }
        var metadata = metadataStore.load()
        var peers: [PairedPeer] = []
        for device in devices {
            if let existing = metadata.first(where: { $0.id == device.deviceId.description }) {
                var peer = existing
                peer.deviceName = device.deviceName
                peers.append(peer)
            } else {
                let peer = PairedPeer(
                    id: device.deviceId.description,
                    deviceName: device.deviceName,
                    magicDNS: nil,
                    pairedAt: device.pairedAt
                )
                peers.append(peer)
                metadata.insert(peer, at: 0)
            }
        }
        metadataStore.save(metadata)
        pairedPeers = peers
        recomputeStatus()
    }

    private func reconcilePeerHosts() {
        guard !discoveredPeers.isEmpty else { return }
        var peers = pairedPeers
        var changed = false
        for index in peers.indices {
            if peers[index].magicDNS != nil { continue }
            if let match = discoveredPeers.first(where: {
                $0.hostname == peers[index].deviceName || $0.dnsName == peers[index].magicDNS
            }), TailscaleHost.isMagicDNS(match.dnsName) {
                peers[index].magicDNS = match.dnsName
                changed = true
            }
        }
        if changed {
            pairedPeers = peers
            metadataStore.save(peers)
        }
    }

    private func persistSettings() {
        settingsStore.save(
            AppSettings(
                autoSync: autoSync,
                serverPort: serverPort,
                launchAtLogin: launchAtLogin,
                showMirroredNotifications: showMirroredNotifications,
                syncMedia: syncMedia,
                maxImageBytes: maxImageBytes,
                maxImageDimension: maxImageDimension,
                allowedActions: Array(allowedActions).sorted(),
                allowScreenView: allowScreenView,
                allowPhoneTerminal: allowPhoneTerminal,
                allowScreenControl: allowScreenControl
            )
        )
    }

    private func applyClipboardMediaSettings() {
        guard let controller = clipboard as? PasteboardController else { return }
        controller.syncMedia = syncMedia
        controller.maxImageBytes = maxImageBytes
        controller.maxImageDimension = maxImageDimension
    }

    private func applyLaunchAtLoginPreference() {
        do {
            try launchAtLoginController.setEnabled(launchAtLogin)
        } catch {
            // Unsigned local builds often cannot register a login item.
        }
    }

    private func publishHistory() {
        history = historyStore.entries
    }

    private func recomputeStatus() {
        let online = tailscaleSelf?.online == true
        status = SyncStatus.derive(
            tailscaleOnline: online,
            autoSync: autoSync,
            hasPairedPeer: !pairedPeers.isEmpty,
            peerSessionActive: peerSessionActive
        )
    }

    private static func describeDiscovery(_ error: Error) -> String {
        if let discoveryError = error as? DiscoveryError {
            switch discoveryError {
            case .tailscaleNotInstalled:
                return "Tailscale is not installed."
            case .tailscaleNotRunning, .notOnTailnet:
                return "Tailscale is not running."
            case .jsonDecodeFailed:
                return "Tailscale status could not be read."
            }
        }
        return "Tailscale is unreachable."
    }

    func refreshPhoneFiles() async {
        guard sender != nil else {
            phoneBrowseError = "Pair a phone before browsing files."
            phoneFileEntries = []
            phoneListings = [:]
            rebuildPhoneFileTree()
            return
        }
        if peerSessionActive && !peerSupportsFileBrowse {
            phoneBrowseError = "Update the phone app to browse files. You can still upload with Send File."
            phoneFileEntries = FileBrowsePath.roots.map { FileListEntry(name: $0, directory: true) }
            phoneListings = [:]
            rebuildPhoneFileTree()
            return
        }
        phoneBrowseLoading = true
        phoneBrowseError = nil
        phoneListings = [:]
        phoneListQueue = []
        phoneListInFlight = nil
        rebuildPhoneFileTree()
        enqueuePhoneList("")
        for root in FileBrowsePath.roots {
            enqueuePhoneList(root)
        }
        await pumpPhoneListQueue()
    }

    func expandPhoneFolder(_ path: String) async {
        guard peerSupportsFileBrowse else { return }
        guard phoneListings[path] == nil else { return }
        enqueuePhoneList(path)
        await pumpPhoneListQueue()
    }

    func openPhoneFolder(_ name: String) async {
        guard let next = FileBrowsePath.joining(phoneBrowsePath, name) else { return }
        phoneBrowsePath = next
        await expandPhoneFolder(next)
    }

    func openPhoneParentFolder() async {
        phoneBrowsePath = FileBrowsePath.parent(of: phoneBrowsePath)
        await expandPhoneFolder(phoneBrowsePath)
    }

    func downloadPhoneFile(_ entry: FileListEntry) async {
        guard !entry.directory else { return }
        guard let path = FileBrowsePath.joining(phoneBrowsePath, entry.name) else {
            phoneBrowseError = "That filename is not allowed."
            return
        }
        await downloadPhoneFile(at: path)
    }

    func downloadPhoneFile(at path: String) async {
        guard let sanitized = FileBrowsePath.sanitize(path), sanitized.contains("/") else {
            phoneBrowseError = "That filename is not allowed."
            finishPhonePullWaiters(nil)
            return
        }
        let filename = String(sanitized.split(separator: "/").last ?? "")
        guard sender != nil else {
            lastActionMessage = "Pair a phone before downloading a file."
            finishPhonePullWaiters(nil)
            return
        }
        if peerSessionActive && !peerSupportsFileBrowse {
            lastActionMessage = "Update the phone app to download files from the explorer."
            finishPhonePullWaiters(nil)
            return
        }
        pendingPhonePullFilename = filename
        do {
            try await sendFileDropEnvelope(type: .filePull, payload: FilePullRequest(path: sanitized))
            lastActionMessage = "Downloading \(filename) from the phone."
            lastError = nil
        } catch {
            pendingPhonePullFilename = nil
            lastError = "Could not start the download."
            finishPhonePullWaiters(nil)
        }
    }

    func pullPhoneFileForDrag(path: String) async -> URL? {
        if let existing = lastReceivedFileURL,
           existing.lastPathComponent == URL(fileURLWithPath: path).lastPathComponent,
           FileManager.default.fileExists(atPath: existing.path) {
            return existing
        }
        await downloadPhoneFile(at: path)
        if lastError != nil || phoneBrowseError != nil {
            return nil
        }
        return await withCheckedContinuation { continuation in
            phonePullWaiters.append(continuation)
        }
    }

    func openPhoneItem(_ node: PhoneFileNode) async {
        if node.directory {
            phoneBrowsePath = node.path
            await expandPhoneFolder(node.path)
            return
        }
        let url = await pullPhoneFileForOpen(path: node.path)
        if let url {
            NSWorkspace.shared.open(url)
        }
    }

    func renamePhoneItem(path: String, newName: String) async {
        guard canManage(path) else { return }
        guard let sanitizedName = FileNameSanitizer.sanitize(newName) else {
            phoneBrowseError = "That filename is not allowed."
            return
        }
        do {
            try await sendFileDropEnvelope(
                type: .fileRename,
                payload: FileRenameRequest(path: path, newName: sanitizedName)
            )
            lastActionMessage = "Renaming \(URL(fileURLWithPath: path).lastPathComponent)…"
            lastError = nil
        } catch {
            lastError = "Could not rename that item."
        }
    }

    func deletePhoneItem(path: String) async {
        guard canManage(path) else { return }
        do {
            try await sendFileDropEnvelope(type: .fileDelete, payload: FileDeleteRequest(path: path))
            lastActionMessage = "Deleting \(URL(fileURLWithPath: path).lastPathComponent)…"
            lastError = nil
        } catch {
            lastError = "Could not delete that item."
        }
    }

    private func canManage(_ path: String) -> Bool {
        guard let sanitized = FileBrowsePath.sanitize(path), sanitized.contains("/") else {
            phoneBrowseError = "The phone folders themselves cannot be renamed or deleted."
            return false
        }
        guard sender != nil else {
            lastActionMessage = "Pair a phone before changing files."
            return false
        }
        if peerSessionActive && !peerSupportsFileManage {
            lastActionMessage = "Update the phone app to rename or delete files."
            return false
        }
        return true
    }

    private func waitForPulledFile(named filename: String) async -> URL? {
        if lastError != nil { return nil }
        if let url = lastReceivedFileURL,
           url.lastPathComponent == filename,
           FileManager.default.fileExists(atPath: url.path) {
            return url
        }
        return await waitForNextPulledFile()
    }

    /// Always download a fresh copy, then return the saved file so it can be opened.
    private func pullPhoneFileForOpen(path: String) async -> URL? {
        async let pulled = waitForNextPulledFile()
        await downloadPhoneFile(at: path)
        if pendingPhonePullFilename == nil {
            finishPhonePullWaiters(nil)
        }
        return await pulled
    }

    private func waitForNextPulledFile() async -> URL? {
        await withCheckedContinuation { continuation in
            phonePullWaiters.append(continuation)
        }
    }

    private func selectedClearPhoneBrowse() {
        phoneFileEntries = []
        phoneBrowseError = nil
    }

    func chooseAndSendFile() {
        let panel = NSOpenPanel()
        panel.canChooseFiles = true
        panel.canChooseDirectories = false
        panel.allowsMultipleSelection = false
        panel.prompt = "Send"
        guard panel.runModal() == .OK, let url = panel.url else { return }
        Task { await sendFile(at: url) }
    }

    func sendSelectedFiles(_ urls: [URL]) async {
        let files = SendToPhoneSelection.uniqueExistingFiles(urls)
        guard let url = files.first else {
            lastError = "Select a file to send to the phone."
            lastActionMessage = nil
            return
        }
        await sendFile(at: url)
        if files.count > 1, lastError == nil {
            lastActionMessage = "Offered \(url.lastPathComponent) to the paired phone. Macroid sends one file at a time."
        }
    }

    func sendFile(at url: URL) async {
        var isDirectory: ObjCBool = false
        guard FileManager.default.fileExists(atPath: url.path, isDirectory: &isDirectory),
              !isDirectory.boolValue
        else {
            lastError = "Choose a file, not a folder."
            return
        }
        guard sender != nil else {
            lastActionMessage = "Pair a phone before sending a file."
            return
        }
        if peerSessionActive && !peerSupportsFileDrop {
            lastActionMessage = "The paired phone does not advertise file drop yet."
            return
        }
        do {
            let engine = fileDrop
            let offer = try await Task.detached(priority: .userInitiated) {
                try engine.beginSend(fileURL: url)
            }.value
            try await sendFileDropEnvelope(type: .fileDropOffer, payload: offer)
            fileDropProgress = fileDrop.outboundProgress
            lastActionMessage = "Offered \(offer.filename) to the paired phone."
            lastError = nil
        } catch FileDropError.invalidFilename {
            lastError = "That filename is not allowed."
        } catch FileDropError.tooLarge {
            lastError = "Files larger than 256 MiB cannot be sent."
        } catch {
            lastError = "Could not start the file transfer."
        }
    }

    func acceptIncomingFileDrop() async {
        let transferId = pendingFileDrop?.offer.transferId.description
        do {
            let accept = try fileDrop.acceptPending()
            pendingFileDrop = nil
            fileDropProgress = fileDrop.inboundProgress
            await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: transferId)
            try await sendFileDropEnvelope(type: .fileDropAccept, payload: accept)
        } catch {
            lastError = "Could not accept the incoming file."
        }
    }

    func declineIncomingFileDrop() async {
        let transferId = pendingFileDrop?.offer.transferId.description
        let filename = pendingFileDrop?.sanitizedFilename
        do {
            let decline = try fileDrop.decline()
            pendingFileDrop = nil
            await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: transferId)
            try await sendFileDropEnvelope(type: .fileDropAccept, payload: decline)
            lastActionMessage = "Declined the incoming file."
            if let filename {
                recordFileHistory(filename: filename, kind: .declined)
            }
        } catch {
            lastError = "Could not decline the incoming file."
        }
    }

    func cancelFileDrop() async {
        let transferId = pendingFileDrop?.offer.transferId.description
        let filename = pendingFileDrop?.sanitizedFilename
            ?? fileDrop.outboundProgress?.filename
            ?? fileDrop.inboundProgress?.filename
        if let cancel = fileDrop.cancelOutbound() ?? fileDrop.cancelInbound() {
            pendingFileDrop = nil
            fileDropProgress = nil
            await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: transferId)
            try? await sendFileDropEnvelope(type: .fileDropCancel, payload: cancel)
            lastActionMessage = "File transfer cancelled."
            if let filename {
                recordFileHistory(filename: filename, kind: .cancelled)
            }
        }
    }

    private func handleFileDropNotificationAction(accept: Bool, transferId: String?) async {
        guard let transferId else { return }
        guard pendingFileDrop?.offer.transferId.description == transferId else {
            await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: transferId)
            return
        }
        if accept {
            await acceptIncomingFileDrop()
        } else {
            await declineIncomingFileDrop()
        }
    }

    func dispatchFileDrop(_ envelope: AnyEnvelope) async {
        switch envelope.type {
        case .fileDropOffer:
            await handleFileDropOffer(envelope)
        case .fileDropAccept:
            await handleFileDropAccept(envelope)
        case .fileDropChunk:
            handleFileDropChunk(envelope)
        case .fileDropComplete:
            await handleFileDropComplete(envelope)
        case .fileDropCancel:
            if let cancel = try? EnvelopePayload.decode(FileDropCancel.self, from: envelope) {
                fileDrop.handleCancel(cancel)
                pendingFileDrop = fileDrop.pendingIncoming
                fileDropProgress = fileDrop.inboundProgress ?? fileDrop.outboundProgress
                lastActionMessage = "The peer cancelled the file transfer."
                finishPhonePullWaiters(nil)
                if pendingFileDrop == nil {
                    await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: cancel.transferId.description)
                }
            }
        case .fileListResult:
            handleFileListResult(envelope)
        case .fileMutateResult:
            await handleFileMutateResult(envelope)
        case .fileDropAck:
            await handleFileDropAck(envelope)
        default:
            return
        }
    }

    private func handleFileDropAck(_ envelope: AnyEnvelope) async {
        guard let ack = try? EnvelopePayload.decode(FileDropAck.self, from: envelope) else { return }
        guard let pending = pendingOutboundAck, pending.transferId == ack.transferId else { return }
        outboundAckTimeoutTask?.cancel()
        outboundAckTimeoutTask = nil
        pendingOutboundAck = nil
        let filename = FileNameSanitizer.sanitize(ack.filename) ?? pending.filename
        noteDeliveredFile(filename)
        lastActionMessage = "The phone received \(filename)."
        lastError = nil
        recordFileHistory(filename: filename, kind: .delivered)
        await fileDropNotificationPresenter.presentTransferStatus(
            title: "File received",
            body: "The phone received \(filename)."
        )
    }

    private func handleFileListResult(_ envelope: AnyEnvelope) {
        guard let result = try? EnvelopePayload.decode(FileListResult.self, from: envelope) else {
            phoneBrowseError = "The phone sent an invalid file listing."
            finishPhonePullWaiters(nil)
            finishPhoneListRequest()
            return
        }
        guard let path = FileBrowsePath.sanitize(result.path) else {
            phoneBrowseError = "The phone sent an invalid file listing."
            finishPhonePullWaiters(nil)
            finishPhoneListRequest()
            return
        }
        if let error = result.error, !error.isEmpty {
            phoneBrowseError = browseErrorMessage(error)
            if pendingPhonePullFilename != nil || !phonePullWaiters.isEmpty {
                pendingPhonePullFilename = nil
                finishPhonePullWaiters(nil)
            }
            finishPhoneListRequest()
            return
        } else if path == phoneBrowsePath || path.isEmpty {
            phoneBrowseError = nil
        }
        let entries = result.entries.compactMap { entry -> FileListEntry? in
            guard let name = FileNameSanitizer.sanitize(entry.name) else { return nil }
            return FileListEntry(
                name: name,
                directory: entry.directory,
                byteLength: entry.byteLength,
                modifiedAt: entry.modifiedAt
            )
        }
        phoneListings[path] = entries
        if path == phoneBrowsePath || path.isEmpty {
            phoneFileEntries = entries
        }
        if path.isEmpty {
            for entry in entries where entry.directory {
                enqueuePhoneList(entry.name)
            }
        } else {
            for entry in entries where entry.directory {
                if let child = FileBrowsePath.joining(path, entry.name) {
                    enqueuePhoneList(child)
                }
            }
        }
        rebuildPhoneFileTree()
        finishPhoneListRequest()
    }

    private func enqueuePhoneList(_ path: String) {
        guard let sanitized = FileBrowsePath.sanitize(path) else { return }
        if phoneListInFlight == sanitized { return }
        if phoneListQueue.contains(sanitized) { return }
        if phoneListings[sanitized] != nil { return }
        phoneListQueue.append(sanitized)
    }

    private func pumpPhoneListQueue() async {
        guard phoneListInFlight == nil else { return }
        guard !phoneListQueue.isEmpty else {
            phoneBrowseLoading = false
            return
        }
        let path = phoneListQueue.removeFirst()
        phoneListInFlight = path
        phoneBrowseLoading = true
        do {
            try await sendFileDropEnvelope(type: .fileList, payload: FileListRequest(path: path))
        } catch {
            phoneBrowseLoading = false
            phoneListInFlight = nil
            phoneBrowseError = "Could not list files on the phone."
        }
    }

    private func finishPhoneListRequest() {
        phoneListInFlight = nil
        Task { await pumpPhoneListQueue() }
    }

    private func rebuildPhoneFileTree() {
        phoneFileTree = PhoneFileTree.roots(
            listings: phoneListings,
            supportsBrowse: peerSupportsFileBrowse
        )
    }

    private func finishPhonePullWaiters(_ url: URL?) {
        let waiters = phonePullWaiters
        phonePullWaiters.removeAll()
        waiters.forEach { $0.resume(returning: url) }
    }

    private func handleFileMutateResult(_ envelope: AnyEnvelope) async {
        guard let result = try? EnvelopePayload.decode(FileMutateResult.self, from: envelope) else {
            phoneBrowseError = "The phone sent an invalid file change result."
            return
        }
        if result.ok {
            phoneBrowseError = nil
            lastError = nil
            let name = URL(fileURLWithPath: result.newPath ?? result.path).lastPathComponent
            lastActionMessage = result.newPath == nil
                ? "Deleted \(URL(fileURLWithPath: result.path).lastPathComponent)."
                : "Renamed to \(name)."
            await refreshPhoneFiles()
        } else {
            phoneBrowseError = mutateErrorMessage(result.error)
        }
    }

    private func mutateErrorMessage(_ error: String?) -> String {
        switch error {
        case "invalid_path":
            return "That path is not available."
        case "invalid_name":
            return "That filename is not allowed."
        case "not_found":
            return "The phone could not find that item."
        case "exists":
            return "An item with that name already exists."
        case "permission":
            return "The phone did not allow that file change."
        case "unsupported":
            return "Update the phone app to rename or delete files."
        default:
            return "The phone could not change that item."
        }
    }

    private func browseErrorMessage(_ error: String) -> String {
        switch error {
        case "invalid_path":
            return "That folder is not available."
        case "not_found":
            pendingPhonePullFilename = nil
            return "The phone could not find that file."
        case "too_large":
            pendingPhonePullFilename = nil
            return "Files larger than 256 MiB cannot be downloaded."
        case "busy":
            pendingPhonePullFilename = nil
            return "A file transfer is already in progress."
        default:
            return "The phone could not complete that file request."
        }
    }

    private func handleFileDropOffer(_ envelope: AnyEnvelope) async {
        guard let offer = try? EnvelopePayload.decode(FileDropOffer.self, from: envelope) else {
            return
        }
        let senderName = pairedPeers.first(where: { $0.id == envelope.sourceDeviceId.description })?.deviceName
            ?? "Paired device"
        do {
            pendingFileDrop = try fileDrop.handleOffer(offer, senderName: senderName)
            if let pending = pendingFileDrop,
               let pulled = pendingPhonePullFilename,
               pending.sanitizedFilename == pulled {
                pendingPhonePullFilename = nil
                lastActionMessage = "Downloading \(pending.sanitizedFilename) from the phone."
                await acceptIncomingFileDrop()
                return
            }
            lastActionMessage = "Incoming file \(pendingFileDrop?.sanitizedFilename ?? offer.filename) needs confirmation."
            if let pending = pendingFileDrop {
                await fileDropNotificationPresenter.requestAuthorization()
                guard pendingFileDrop?.offer.transferId == offer.transferId else { return }
                // Present even when authorization failed so the Mac still asks
                // before any bytes are written.
                await fileDropNotificationPresenter.presentIncomingFileDrop(
                    IncomingFileDropNotification(
                        transferId: pending.offer.transferId.description,
                        filename: pending.sanitizedFilename,
                        byteLength: pending.offer.byteLength,
                        senderName: pending.senderName
                    )
                )
                if pendingFileDrop?.offer.transferId != offer.transferId {
                    await fileDropNotificationPresenter.dismissIncomingFileDrop(
                        matching: offer.transferId.description
                    )
                }
            }
        } catch FileDropError.invalidFilename {
            let decline = FileDropAccept(
                transferId: offer.transferId,
                accepted: false,
                resumeOffset: 0,
                reason: "invalid_filename"
            )
            try? await sendFileDropEnvelope(type: .fileDropAccept, payload: decline)
        } catch FileDropError.tooLarge {
            let decline = FileDropAccept(
                transferId: offer.transferId,
                accepted: false,
                resumeOffset: 0,
                reason: "too_large"
            )
            try? await sendFileDropEnvelope(type: .fileDropAccept, payload: decline)
        } catch FileDropError.busy {
            let decline = FileDropAccept(
                transferId: offer.transferId,
                accepted: false,
                resumeOffset: 0,
                reason: "busy"
            )
            try? await sendFileDropEnvelope(type: .fileDropAccept, payload: decline)
        } catch {
            lastError = "Incoming file offer was rejected."
        }
    }

    private func handleFileDropAccept(_ envelope: AnyEnvelope) async {
        guard let accept = try? EnvelopePayload.decode(FileDropAccept.self, from: envelope) else {
            return
        }
        let outboundName = fileDrop.outboundOffer?.filename
        do {
            try fileDrop.handleAccept(accept)
            fileDropProgress = fileDrop.outboundProgress
            try await pumpOutboundChunks()
        } catch FileDropError.cancelled {
            fileDropProgress = nil
            lastActionMessage = "The phone declined the file."
            if let outboundName {
                recordFileHistory(filename: outboundName, kind: .declined)
            }
        } catch {
            fileDropProgress = nil
            lastError = "File transfer failed after the peer responded."
            if let outboundName {
                recordFileHistory(filename: outboundName, kind: .failed)
            }
        }
    }

    private func handleFileDropChunk(_ envelope: AnyEnvelope) {
        guard let chunk = try? EnvelopePayload.decode(FileDropChunk.self, from: envelope) else {
            Task { await cancelInboundFileDrop() }
            return
        }
        do {
            try fileDrop.handleChunk(chunk)
            fileDropProgress = fileDrop.inboundProgress
        } catch {
            lastError = "A file chunk failed integrity checks."
            Task { await cancelInboundFileDrop() }
        }
    }

    private func cancelInboundFileDrop() async {
        if let cancel = fileDrop.cancelInbound() {
            pendingFileDrop = nil
            fileDropProgress = fileDrop.outboundProgress
            await fileDropNotificationPresenter.dismissIncomingFileDrop(matching: cancel.transferId.description)
            try? await sendFileDropEnvelope(type: .fileDropCancel, payload: cancel)
            lastActionMessage = "File transfer cancelled."
        }
    }

    private func handleFileDropComplete(_ envelope: AnyEnvelope) async {
        guard let complete = try? EnvelopePayload.decode(FileDropComplete.self, from: envelope) else {
            lastError = "The file checksum message was invalid."
            Task { await cancelFileDrop() }
            return
        }
        do {
            let saved = try await fileDrop.completeInbound(complete)
            fileDropProgress = nil
            noteReceivedFile(saved)
            finishPhonePullWaiters(saved)
            lastActionMessage = "Received \(saved.lastPathComponent) and saved it to Downloads."
            lastError = nil
            recordFileHistory(filename: saved.lastPathComponent, kind: .received)
            try? await sendFileDropEnvelope(
                type: .fileDropAck,
                payload: FileDropAck(transferId: complete.transferId, filename: saved.lastPathComponent)
            )
            await fileDropNotificationPresenter.presentTransferStatus(
                title: "File received",
                body: "Saved \(saved.lastPathComponent) to Downloads."
            )
        } catch FileDropError.cancelled {
            fileDropProgress = fileDrop.inboundProgress ?? fileDrop.outboundProgress
            finishPhonePullWaiters(nil)
        } catch {
            fileDropProgress = nil
            lastError = "The received file failed SHA-256 verification and was discarded."
            finishPhonePullWaiters(nil)
        }
    }

    func revealLastReceivedFile() {
        guard let url = lastReceivedFileURL else { return }
        NSWorkspace.shared.activateFileViewerSelecting([url])
    }

    func clearLastReceivedFile() {
        lastReceivedDismissTask?.cancel()
        lastReceivedDismissTask = nil
        lastReceivedFileName = nil
        lastReceivedFileURL = nil
    }

    private func noteReceivedFile(_ url: URL) {
        lastReceivedDismissTask?.cancel()
        lastReceivedFileName = url.lastPathComponent
        lastReceivedFileURL = url
        let delay = fileDropCompletionDismissDelay
        lastReceivedDismissTask = Task { [weak self] in
            let nanoseconds = UInt64(max(0, delay) * 1_000_000_000)
            try? await Task.sleep(nanoseconds: nanoseconds)
            guard !Task.isCancelled else { return }
            self?.clearLastReceivedFile()
        }
    }

    private func clearMediaProgress() {
        mediaProgress = nil
        mediaTransferLabel = nil
        mediaTransferInbound = false
        mediaBytesTransferred = nil
        mediaByteLength = nil
    }

    private func pumpOutboundChunks() async throws {
        while let chunk = try fileDrop.nextChunk() {
            try await sendFileDropEnvelope(type: .fileDropChunk, payload: chunk)
            fileDropProgress = fileDrop.outboundProgress
        }
        let filename = fileDrop.outboundOffer?.filename ?? "file"
        let complete = try fileDrop.completeMessage()
        try await sendFileDropEnvelope(type: .fileDropComplete, payload: complete)
        fileDropProgress = nil
        pendingOutboundAck = (complete.transferId, filename)
        lastActionMessage = "Sent \(filename). Waiting for the phone to confirm."
        recordFileHistory(filename: filename, kind: .sent)
        outboundAckTimeoutTask?.cancel()
        outboundAckTimeoutTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 8_000_000_000)
            guard !Task.isCancelled else { return }
            self?.noteOutboundAckTimedOut(transferId: complete.transferId, filename: filename)
        }
    }

    private func noteOutboundAckTimedOut(transferId: LowercaseUUID, filename: String) {
        guard pendingOutboundAck?.transferId == transferId else { return }
        pendingOutboundAck = nil
        lastActionMessage = "Sent \(filename)."
    }

    func clearFileHistory() {
        fileHistoryStore.clear()
        fileHistoryStore.save()
        fileHistory = []
    }

    private func recordFileHistory(filename: String, kind: FileTransferHistoryEntry.Kind) {
        fileHistoryStore.record(filename: filename, kind: kind)
        fileHistoryStore.save()
        fileHistory = fileHistoryStore.entries
    }

    private func noteDeliveredFile(_ filename: String) {
        lastDeliveredDismissTask?.cancel()
        lastDeliveredFileName = filename
        let delay = fileDropCompletionDismissDelay
        lastDeliveredDismissTask = Task { [weak self] in
            let nanoseconds = UInt64(max(0, delay) * 1_000_000_000)
            try? await Task.sleep(nanoseconds: nanoseconds)
            guard !Task.isCancelled else { return }
            self?.lastDeliveredFileName = nil
        }
    }

    private func resumeOutboundFileDropIfNeeded() async {
        guard let offer = fileDrop.resumeOfferIfNeeded() else { return }
        try? await sendFileDropEnvelope(type: .fileDropOffer, payload: offer)
    }

    private func sendFileDropEnvelope<T: Encodable>(type: MessageType, payload: T) async throws {
        guard let sender else { throw TransportError.unauthorized }
        let envelope = AnyEnvelope(
            type: type,
            sourceDeviceId: deviceId,
            payload: try EnvelopePayload.encode(payload)
        )
        try await sender.send(envelope)
    }

    func refreshScreenRecordingPermission() {
        screenRecordingGranted = screenCapturer.hasPermission()
        if !allowScreenView {
            screenViewStatusMessage = ScreenCapturePermissionCopy.disabled
        } else if screenStreamActive {
            screenViewStatusMessage = ScreenCapturePermissionCopy.streaming
        } else if screenRecordingGranted {
            screenViewStatusMessage = ScreenCapturePermissionCopy.granted
        } else {
            screenViewStatusMessage = ScreenCapturePermissionCopy.missing
        }
    }

    func requestScreenRecordingPermission() {
        _ = screenCapturer.requestPermission()
        refreshScreenRecordingPermission()
        if !screenRecordingGranted {
            permissionGuide.open(.screenRecording) { [weak self] in
                self?.refreshScreenRecordingPermission()
                return self?.screenRecordingGranted == true
            }
        }
    }

    func dispatchScreen(_ envelope: AnyEnvelope) async {
        switch envelope.type {
        case .screenStart:
            let start = (try? EnvelopePayload.decode(ScreenStart.self, from: envelope)) ?? ScreenStart()
            await startScreenStream(start, from: envelope.sourceDeviceId)
        case .screenStop:
            await stopScreenControl(notifyPeer: true)
            await stopScreenStream(notifyPeer: true)
        case .screenControl:
            guard let control = try? EnvelopePayload.decode(ScreenControl.self, from: envelope) else {
                return
            }
            await handleScreenControl(control, from: envelope.sourceDeviceId)
        case .screenPointer:
            guard let pointer = try? EnvelopePayload.decode(ScreenPointer.self, from: envelope) else {
                return
            }
            await handleScreenPointer(pointer, from: envelope.sourceDeviceId)
        case .screenKey:
            guard let key = try? EnvelopePayload.decode(ScreenKey.self, from: envelope) else {
                return
            }
            await handleScreenKey(key, from: envelope.sourceDeviceId)
        default:
            return
        }
    }

    private func startScreenStream(_ start: ScreenStart, from peerId: LowercaseUUID) async {
        guard peerSessionActive else { return }
        guard peerSupportsScreenView else {
            await sendScreenStatus(
                ScreenStatus(state: .unavailable, reason: "capability_missing"),
                to: peerId
            )
            return
        }
        guard allowScreenView else {
            await sendScreenStatus(
                ScreenStatus(state: .unavailable, reason: "disabled_on_host"),
                to: peerId
            )
            return
        }
        if !screenCapturer.hasPermission() {
            _ = screenCapturer.requestPermission()
        }
        refreshScreenRecordingPermission()
        guard screenCapturer.hasPermission() else {
            screenStreamActive = false
            screenViewStatusMessage = ScreenCapturePermissionCopy.missing
            await sendScreenStatus(
                ScreenStatus(state: .permissionRequired, reason: "screen_recording_denied"),
                to: peerId
            )
            return
        }

        screenStreamTask?.cancel()
        screenCapturer.beginCapture()
        screenStreamPeerId = peerId
        screenStreamActive = true
        screenViewStatusMessage = ScreenCapturePermissionCopy.streaming
        let maxWidth = start.resolvedMaxWidth
        let maxHeight = start.resolvedMaxHeight
        let fps = start.resolvedMaxFps
        let quality = start.resolvedQuality
        let interval = UInt64(1_000_000_000 / UInt64(max(1, fps)))

        do {
            let first = try await screenCapturer.captureJPEG(
                maxWidth: maxWidth,
                maxHeight: maxHeight,
                quality: quality
            )
            await sendScreenStatus(
                ScreenStatus(state: .streaming, width: first.width, height: first.height),
                to: peerId
            )
            try await sendScreenFrame(first, to: peerId)
        } catch ScreenCaptureError.permissionDenied {
            screenCapturer.endCapture()
            screenStreamActive = false
            refreshScreenRecordingPermission()
            await sendScreenStatus(
                ScreenStatus(state: .permissionRequired, reason: "screen_recording_denied"),
                to: peerId
            )
            return
        } catch ScreenCaptureError.noDisplay {
            screenCapturer.endCapture()
            screenStreamActive = false
            await sendScreenStatus(
                ScreenStatus(state: .unavailable, reason: "no_display"),
                to: peerId
            )
            return
        } catch {
            screenCapturer.endCapture()
            screenStreamActive = false
            await sendScreenStatus(
                ScreenStatus(state: .error, reason: "capture_failed"),
                to: peerId
            )
            return
        }

        screenStreamTask = Task { [weak self] in
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: interval)
                guard !Task.isCancelled else { return }
                await self?.captureAndSendScreenFrame(
                    maxWidth: maxWidth,
                    maxHeight: maxHeight,
                    quality: quality,
                    peerId: peerId
                )
            }
        }
    }

    private func captureAndSendScreenFrame(
        maxWidth: Int,
        maxHeight: Int,
        quality: Int,
        peerId: LowercaseUUID
    ) async {
        guard screenStreamActive, screenStreamPeerId == peerId else { return }
        do {
            let frame = try await screenCapturer.captureJPEG(
                maxWidth: maxWidth,
                maxHeight: maxHeight,
                quality: quality
            )
            try await sendScreenFrame(frame, to: peerId)
        } catch ScreenCaptureError.permissionDenied {
            await stopScreenStream(notifyPeer: false)
            refreshScreenRecordingPermission()
            await sendScreenStatus(
                ScreenStatus(state: .permissionRequired, reason: "screen_recording_denied"),
                to: peerId
            )
        } catch {
            await stopScreenStream(notifyPeer: false)
            await sendScreenStatus(
                ScreenStatus(state: .error, reason: "capture_failed"),
                to: peerId
            )
        }
    }

    func refreshAccessibilityPermission() {
        accessibilityGranted = inputInjector.hasPermission()
        if !allowScreenControl {
            screenControlStatusMessage = ScreenControlPermissionCopy.disabled
        } else if screenControlActive {
            screenControlStatusMessage = ScreenControlPermissionCopy.active
        } else if accessibilityGranted {
            screenControlStatusMessage = ScreenControlPermissionCopy.granted
        } else {
            screenControlStatusMessage = ScreenControlPermissionCopy.missing
        }
    }

    private func handleScreenControl(_ control: ScreenControl, from peerId: LowercaseUUID) async {
        if !control.enabled {
            await stopScreenControl(notifyPeer: true)
            return
        }
        await startScreenControl(from: peerId)
    }

    private func startScreenControl(from peerId: LowercaseUUID) async {
        guard peerSessionActive else { return }
        guard peerSupportsScreenControl else {
            await sendScreenControlStatus(
                ScreenControlStatus(state: .unavailable, reason: "capability_missing"),
                to: peerId
            )
            return
        }
        guard allowScreenControl else {
            refreshAccessibilityPermission()
            await sendScreenControlStatus(
                ScreenControlStatus(state: .unavailable, reason: "disabled_on_host"),
                to: peerId
            )
            return
        }
        guard allowScreenView else {
            await sendScreenControlStatus(
                ScreenControlStatus(state: .unavailable, reason: "screen_view_disabled"),
                to: peerId
            )
            return
        }
        guard screenStreamActive, screenStreamPeerId == peerId else {
            await sendScreenControlStatus(
                ScreenControlStatus(state: .unavailable, reason: "screen_not_streaming"),
                to: peerId
            )
            return
        }
        if !inputInjector.hasPermission() {
            if !accessibilityControlPrompted {
                accessibilityControlPrompted = true
                _ = inputInjector.requestPermission()
            }
        }
        refreshAccessibilityPermission()
        guard inputInjector.hasPermission() else {
            screenControlActive = false
            screenControlStatusMessage = ScreenControlPermissionCopy.missing
            await sendScreenControlStatus(
                ScreenControlStatus(state: .permissionRequired, reason: "accessibility_denied"),
                to: peerId
            )
            return
        }
        screenControlPeerId = peerId
        screenControlActive = true
        refreshAccessibilityPermission()
        await sendScreenControlStatus(ScreenControlStatus(state: .ready), to: peerId)
    }

    private func handleScreenPointer(_ pointer: ScreenPointer, from peerId: LowercaseUUID) async {
        guard canInjectControl(from: peerId), pointer.isValid else { return }
        if pointer.action == .move {
            let now = Date()
            if let lastPointerMoveAt, now.timeIntervalSince(lastPointerMoveAt) < pointerMoveMinInterval {
                return
            }
            lastPointerMoveAt = now
        }
        do {
            try inputInjector.injectPointer(pointer)
        } catch InputInjectionError.permissionDenied {
            await failScreenControl(reason: "accessibility_denied", permissionRequired: true, to: peerId)
        } catch InputInjectionError.invalidEvent {
            return
        } catch {
            await failScreenControl(reason: "injection_failed", permissionRequired: false, to: peerId)
        }
    }

    private func handleScreenKey(_ key: ScreenKey, from peerId: LowercaseUUID) async {
        guard canInjectControl(from: peerId), key.isValid else { return }
        do {
            try inputInjector.injectKey(key)
        } catch InputInjectionError.permissionDenied {
            await failScreenControl(reason: "accessibility_denied", permissionRequired: true, to: peerId)
        } catch InputInjectionError.invalidEvent {
            return
        } catch {
            await failScreenControl(reason: "injection_failed", permissionRequired: false, to: peerId)
        }
    }

    private func canInjectControl(from peerId: LowercaseUUID) -> Bool {
        peerSessionActive
            && allowScreenControl
            && screenControlActive
            && screenStreamActive
            && screenControlPeerId == peerId
            && screenStreamPeerId == peerId
    }

    private func failScreenControl(reason: String, permissionRequired: Bool, to peerId: LowercaseUUID) async {
        await stopScreenControl(notifyPeer: false)
        refreshAccessibilityPermission()
        if permissionRequired {
            await sendScreenControlStatus(
                ScreenControlStatus(state: .permissionRequired, reason: reason),
                to: peerId
            )
        } else {
            await sendScreenControlStatus(
                ScreenControlStatus(state: .error, reason: reason),
                to: peerId
            )
        }
    }

    private func stopScreenControl(notifyPeer: Bool) async {
        let peerId = screenControlPeerId
        let wasActive = screenControlActive
        inputInjector.releaseHeldButtons()
        lastPointerMoveAt = nil
        screenControlPeerId = nil
        screenControlActive = false
        accessibilityControlPrompted = false
        refreshAccessibilityPermission()
        if notifyPeer, wasActive, let peerId {
            await sendScreenControlStatus(ScreenControlStatus(state: .stopped), to: peerId)
        }
    }

    private func sendScreenControlStatus(_ status: ScreenControlStatus, to peerId: LowercaseUUID) async {
        try? await sendScreenEnvelope(type: .screenControlStatus, payload: status, to: peerId)
    }

    private func stopScreenStream(notifyPeer: Bool) async {
        await stopScreenControl(notifyPeer: notifyPeer)
        screenStreamTask?.cancel()
        screenStreamTask = nil
        screenCapturer.endCapture()
        let peerId = screenStreamPeerId
        screenStreamPeerId = nil
        let wasActive = screenStreamActive
        screenStreamActive = false
        refreshScreenRecordingPermission()
        if notifyPeer, wasActive, let peerId {
            await sendScreenStatus(ScreenStatus(state: .stopped), to: peerId)
        }
    }

    private func sendScreenFrame(_ frame: CapturedScreenFrame, to peerId: LowercaseUUID) async throws {
        let sourceDeviceId = deviceId
        let envelope = try await Task.detached(priority: .userInitiated) {
            let payload = try ScreenFrame.jpeg(data: frame.jpeg, width: frame.width, height: frame.height)
            return AnyEnvelope(
                type: .screenFrame,
                sourceDeviceId: sourceDeviceId,
                payload: try EnvelopePayload.encode(payload)
            )
        }.value
        guard let sender else { throw TransportError.unauthorized }
        try await sender.send(envelope, to: peerId)
    }

    private func sendScreenStatus(_ status: ScreenStatus, to peerId: LowercaseUUID) async {
        try? await sendScreenEnvelope(type: .screenStatus, payload: status, to: peerId)
    }

    private func sendScreenEnvelope<T: Encodable>(
        type: MessageType,
        payload: T,
        to peerId: LowercaseUUID
    ) async throws {
        guard let sender else { throw TransportError.unauthorized }
        let envelope = AnyEnvelope(
            type: type,
            sourceDeviceId: deviceId,
            payload: try EnvelopePayload.encode(payload)
        )
        try await sender.send(envelope, to: peerId)
    }

    func setAllowPhoneTerminal(_ enabled: Bool) {
        allowPhoneTerminal = enabled
        persistSettings()
        if !enabled {
            Task {
                await stopTerminalCommand(TerminalStop(), notifyPeer: true)
                await waitUntilTerminalIdle()
                resetTerminalWorkingDirectory()
                await publishTerminalIdleIfReady(force: true)
            }
        } else {
            Task { await publishTerminalIdleIfReady() }
        }
        refreshTerminalStatusMessage()
    }

    func dispatchTerminal(_ envelope: AnyEnvelope) async {
        switch envelope.type {
        case .terminalRun:
            guard let run = try? EnvelopePayload.decode(TerminalRun.self, from: envelope) else {
                await sendTerminalStatus(
                    TerminalStatus(state: .error, reason: "invalid_command"),
                    to: envelope.sourceDeviceId
                )
                return
            }
            await startTerminalCommand(run, from: envelope.sourceDeviceId)
        case .terminalStop:
            let stop = (try? EnvelopePayload.decode(TerminalStop.self, from: envelope)) ?? TerminalStop()
            await stopTerminalCommand(stop, notifyPeer: true)
        default:
            return
        }
    }

    private func startTerminalCommand(_ run: TerminalRun, from peerId: LowercaseUUID) async {
        guard peerSessionActive else { return }
        guard peerSupportsTerminal else {
            await sendTerminalStatus(
                TerminalStatus(commandId: run.commandId, state: .unavailable, reason: "capability_missing"),
                to: peerId
            )
            return
        }
        guard allowPhoneTerminal else {
            refreshTerminalStatusMessage()
            await sendTerminalStatus(
                TerminalStatus(commandId: run.commandId, state: .permissionRequired, reason: "terminal_disabled"),
                to: peerId
            )
            return
        }
        guard let command = run.sanitizedCommand else {
            await sendTerminalStatus(
                TerminalStatus(commandId: run.commandId, state: .error, reason: "invalid_command"),
                to: peerId
            )
            return
        }
        if terminalCommandRunning || shellRunner.isRunning {
            await sendTerminalStatus(
                TerminalStatus(commandId: run.commandId, state: .unavailable, reason: "busy"),
                to: peerId
            )
            return
        }

        shellRunner.resetStop()
        terminalCommandId = run.commandId
        terminalPeerId = peerId
        terminalSeq = 0
        terminalCommandText = command
        terminalCommandRunning = true
        refreshTerminalStatusMessage()
        await sendTerminalStatus(
            TerminalStatus(commandId: run.commandId, state: .running),
            to: peerId
        )

        terminalTask = Task { [weak self] in
            guard let self else { return }
            do {
                let result = try await self.shellRunner.run(
                    command: command,
                    workingDirectory: self.terminalWorkingDirectory
                ) { stream, text in
                    await self.emitTerminalOutput(stream: stream, text: text, commandId: run.commandId, peerId: peerId)
                }
                await self.finishTerminalCommand(result, commandId: run.commandId, peerId: peerId)
            } catch ShellRunnerError.invalidCommand {
                await self.failTerminalCommand(commandId: run.commandId, peerId: peerId, reason: "invalid_command")
            } catch ShellRunnerError.busy {
                await self.failTerminalCommand(
                    commandId: run.commandId,
                    peerId: peerId,
                    state: .unavailable,
                    reason: "busy"
                )
            } catch {
                await self.failTerminalCommand(commandId: run.commandId, peerId: peerId, reason: "shell_unavailable")
            }
        }
    }

    private func emitTerminalOutput(
        stream: ShellStreamKind,
        text: String,
        commandId: LowercaseUUID,
        peerId: LowercaseUUID
    ) async {
        guard terminalCommandRunning, terminalCommandId == commandId, terminalPeerId == peerId else { return }
        var remaining = text
        while !remaining.isEmpty {
            let chunk = String(remaining.prefix(MacroidConstants.maxTerminalOutputChunkChars))
            remaining.removeFirst(chunk.count)
            let payload = TerminalOutput(
                commandId: commandId,
                stream: stream == .stderr ? .stderr : .stdout,
                seq: terminalSeq,
                text: chunk
            )
            terminalSeq += 1
            try? await sendTerminalEnvelope(type: .terminalOutput, payload: payload, to: peerId)
        }
    }

    private func finishTerminalCommand(
        _ result: ShellRunResult,
        commandId: LowercaseUUID,
        peerId: LowercaseUUID
    ) async {
        guard terminalCommandId == commandId else { return }
        terminalTask = nil
        terminalCommandRunning = false
        terminalCommandId = nil
        terminalPeerId = nil
        terminalCommandText = nil
        rememberTerminalWorkingDirectory(result.workingDirectory)
        refreshTerminalStatusMessage()
        if result.stopped {
            if terminalStopNotifyPeer {
                await sendTerminalStatus(
                    TerminalStatus(commandId: commandId, state: .stopped),
                    to: peerId
                )
            }
            terminalStopNotifyPeer = false
            return
        }
        let state: TerminalStatusState = result.exitCode == 0 ? .finished : .failed
        await sendTerminalStatus(
            TerminalStatus(commandId: commandId, state: state, exitCode: Int(result.exitCode)),
            to: peerId
        )
    }

    private func failTerminalCommand(
        commandId: LowercaseUUID,
        peerId: LowercaseUUID,
        state: TerminalStatusState = .error,
        reason: String
    ) async {
        guard terminalCommandId == commandId else { return }
        terminalTask = nil
        terminalCommandRunning = false
        terminalCommandId = nil
        terminalPeerId = nil
        terminalCommandText = nil
        refreshTerminalStatusMessage()
        await sendTerminalStatus(
            TerminalStatus(commandId: commandId, state: state, reason: reason),
            to: peerId
        )
    }

    private func stopTerminalCommand(_ stop: TerminalStop, notifyPeer: Bool) async {
        if let requested = stop.commandId, let current = terminalCommandId, requested != current {
            return
        }
        guard terminalCommandRunning || shellRunner.isRunning else { return }
        terminalStopNotifyPeer = notifyPeer
        shellRunner.stop()
    }

    private func refreshTerminalStatusMessage() {
        if terminalCommandRunning {
            terminalStatusMessage = TerminalPermissionCopy.running
        } else if allowPhoneTerminal {
            terminalStatusMessage = TerminalPermissionCopy.enabled
        } else {
            terminalStatusMessage = TerminalPermissionCopy.disabled
        }
    }

    private func sendTerminalStatus(_ status: TerminalStatus, to peerId: LowercaseUUID) async {
        var payload = status
        if payload.cwd == nil {
            payload.cwd = terminalWorkingDirectory
        }
        try? await sendTerminalEnvelope(type: .terminalStatus, payload: payload, to: peerId)
    }

    private func rememberTerminalWorkingDirectory(_ path: String?) {
        guard peerSessionActive, allowPhoneTerminal else {
            resetTerminalWorkingDirectory()
            return
        }
        guard let path, !path.isEmpty, path.count <= 4096 else { return }
        terminalWorkingDirectory = path
    }

    private func resetTerminalWorkingDirectory() {
        terminalWorkingDirectory = FileManager.default.homeDirectoryForCurrentUser.path
    }

    private func waitUntilTerminalIdle() async {
        for _ in 0..<50 {
            if !terminalCommandRunning && !shellRunner.isRunning { return }
            try? await Task.sleep(nanoseconds: 20_000_000)
        }
    }

    private func publishTerminalIdleIfReady(force: Bool = false) async {
        guard peerSessionActive, !terminalCommandRunning else { return }
        guard force || allowPhoneTerminal else { return }
        guard let peerId = activePeer.flatMap({ LowercaseUUID(string: $0.id) }) else { return }
        await sendTerminalStatus(TerminalStatus(state: .idle), to: peerId)
    }

    private func sendTerminalEnvelope<T: Encodable>(
        type: MessageType,
        payload: T,
        to peerId: LowercaseUUID
    ) async throws {
        guard let sender else { throw TransportError.unauthorized }
        let envelope = AnyEnvelope(
            type: type,
            sourceDeviceId: deviceId,
            payload: try EnvelopePayload.encode(payload)
        )
        try await sender.send(envelope, to: peerId)
    }
}
