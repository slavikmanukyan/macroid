import AppKit
import Foundation
import MacroidClipboard
import MacroidDiscovery
import MacroidProtocol
import MacroidTransport
import Observation

/// Coordinates discovery, clipboard watching, pairing UI, and persisted peers.
/// Transport and discovery stay behind the public protocols stubbed on `main`.
@MainActor
@Observable
final class AppModel {
    private(set) var status: SyncStatus = .waiting
    private(set) var pairedPeers: [PairedPeer] = []
    private(set) var history: [ClipboardHistoryEntry] = []
    private(set) var tailscaleSelf: TailscaleSelf?
    private(set) var discoveredPeers: [TailscalePeer] = []
    private(set) var pairingSession: PairingSession?
    private(set) var lastError: String?
    private(set) var lastActionMessage: String?
    private(set) var isBusy = false
    private(set) var peerSessionActive = false

    var autoSync: Bool
    var serverPort: Int
    var launchAtLogin: Bool
    var portDraft: String

    let deviceId: LowercaseUUID
    let deviceName: String

    private let discovery: any TailscaleDiscovering
    private let clipboard: (any ClipboardSyncing)?
    private let pairing: (any PairingService)?
    private let server: (any TailscaleBoundServer)?
    private let tokenStore: any TokenStoring
    private let metadataStore: any PeerMetadataStoring
    private let settingsStore: any SettingsStoring
    private let launchAtLoginController: any LaunchAtLoginControlling
    private let pasteboardReader: any PasteboardReading

    private var historyStore = ClipboardHistory()
    private var started = false
    private var refreshTask: Task<Void, Never>?
    private var pairingExpiryTask: Task<Void, Never>?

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
        deviceName: String = Host.current().localizedName ?? "Mac"
    ) {
        self.discovery = discovery
        self.clipboard = clipboard
        self.pairing = pairing
        self.server = server
        self.tokenStore = tokenStore
        self.metadataStore = metadataStore
        self.settingsStore = settingsStore
        self.launchAtLoginController = launchAtLogin
        self.pasteboardReader = pasteboardReader
        self.deviceName = deviceName
        self.deviceId = settingsStore.loadDeviceId()

        let settings = settingsStore.load()
        self.autoSync = settings.autoSync
        self.serverPort = settings.serverPort
        self.launchAtLogin = settings.launchAtLogin
        self.portDraft = String(settings.serverPort)
        reloadPairedPeers()
        recomputeStatus()
    }

    var activePeer: PairedPeer? { pairedPeers.first }

    var localMagicDNS: String? {
        guard let dns = tailscaleSelf?.dnsName, TailscaleHost.isMagicDNS(dns) else {
            return nil
        }
        return dns
    }

    var pairingHost: String {
        if let magic = localMagicDNS {
            return magic
        }
        if let ip = tailscaleSelf?.tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) }) {
            return ip
        }
        return "my-mac.tailnet.ts.net"
    }

    var tailscaleStatusLine: String {
        guard let selfStatus = tailscaleSelf else {
            return "Tailscale status unavailable"
        }
        if !selfStatus.online {
            return "Tailscale Offline"
        }
        if TailscaleHost.isMagicDNS(selfStatus.dnsName) {
            return selfStatus.dnsName
        }
        return selfStatus.hostname
    }

    func start() async {
        guard !started else {
            await refreshTailscale()
            return
        }
        started = true
        attachClipboardWatcher()
        await registerInboundHandlers()
        await refreshTailscale()
        await startServerIfPossible()
        startPeriodicRefresh()
        applyLaunchAtLoginPreference()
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
        guard let text = pasteboardReader.currentText(), !text.isEmpty else {
            lastActionMessage = "The clipboard is empty."
            return
        }
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            lastActionMessage = "Clipboard text is larger than 1 MiB."
            return
        }
        historyStore.record(snapshot: snapshot, direction: .manualPush)
        publishHistory()
        lastActionMessage = "Clipboard captured for sync."
        lastError = nil
    }

    func copyHistoryItem(_ entry: ClipboardHistoryEntry) {
        let snapshot = ClipboardDigest.snapshot(of: entry.text)
        do {
            try clipboard?.write(snapshot)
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
        isBusy = true
        defer { isBusy = false }
        await refreshTailscale()
        do {
            if let pairing {
                let qr = try await pairing.beginPairing()
                pairingSession = PairingSupport.session(
                    from: qr,
                    deviceName: deviceName,
                    fallbackHost: pairingHost,
                    fallbackPort: serverPort
                )
            } else {
                pairingSession = PairingSupport.session(
                    host: pairingHost,
                    port: serverPort,
                    deviceId: deviceId,
                    deviceName: deviceName
                )
            }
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
        pairingSession = nil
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
        pairingSession = nil
        recomputeStatus()
    }

    func unpair(_ peer: PairedPeer) async {
        isBusy = true
        defer { isBusy = false }
        if let token = try? tokenStore.token(for: peer.id) {
            try? await pairing?.revoke(token: token)
        }
        try? tokenStore.delete(deviceId: peer.id)
        let remaining = metadataStore.load().filter { $0.id != peer.id }
        metadataStore.save(remaining)
        reloadPairedPeers()
        if pairedPeers.isEmpty {
            peerSessionActive = false
        }
        recomputeStatus()
        lastActionMessage = "Unpaired \(peer.deviceName)."
    }

    func markPeerSessionActive(_ active: Bool) {
        peerSessionActive = active
        recomputeStatus()
    }

    func handleLocalClipboardChange(_ snapshot: ClipboardSnapshot) {
        historyStore.record(snapshot: snapshot, direction: .local)
        publishHistory()
    }

    func handleInboundClipboard(_ update: ClipboardUpdate) {
        let sensitive = update.sensitive == true
        if sensitive {
            return
        }
        let snapshot = ClipboardSnapshot(
            text: update.text,
            sha256: update.sha256,
            byteLength: update.byteLength
        )
        do {
            try update.validateInvariants()
            try clipboard?.write(snapshot)
            historyStore.record(
                snapshot: snapshot,
                originApp: update.originApp,
                sensitive: false,
                direction: .remote
            )
            publishHistory()
            peerSessionActive = true
            recomputeStatus()
        } catch {
            lastError = "Inbound clipboard update was rejected."
        }
    }

    private func attachClipboardWatcher() {
        clipboard?.onLocalChange = { [weak self] snapshot in
            Task { @MainActor in
                self?.handleLocalClipboardChange(snapshot)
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
    }

    private func dispatchClipboard(_ envelope: AnyEnvelope) async {
        guard envelope.type == .clipboardUpdate else { return }
        guard let update = try? EnvelopePayload.decode(ClipboardUpdate.self, from: envelope) else {
            return
        }
        handleInboundClipboard(update)
    }

    private func dispatchDevice(_ envelope: AnyEnvelope) async {
        guard envelope.type == .deviceHello else { return }
        guard let hello = try? EnvelopePayload.decode(DeviceHello.self, from: envelope) else {
            return
        }
        peerSessionActive = true
        if let index = pairedPeers.firstIndex(where: { $0.id == hello.deviceId.description }) {
            var peers = pairedPeers
            peers[index].deviceName = hello.deviceName
            metadataStore.save(peers)
            pairedPeers = peers
        }
        recomputeStatus()
    }

    private func startServerIfPossible() async {
        guard let server else { return }
        do {
            try await server.start()
        } catch {
            lastError = "The Tailscale host server could not start."
        }
    }

    private func restartServer() async {
        guard let server else { return }
        try? await server.stop()
        await startServerIfPossible()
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
            await MainActor.run {
                self?.lastActionMessage = "Pairing code expired. Generate a new one."
            }
        }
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
        if !pairedPeers.isEmpty && tailscaleSelf?.online == true && autoSync {
            peerSessionActive = true
        }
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
                launchAtLogin: launchAtLogin
            )
        )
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
}
