import XCTest
@testable import MacroidApp
import MacroidClipboard
import MacroidDiscovery
import MacroidProtocol
import MacroidTransport

@MainActor
final class AppModelTests: XCTestCase {
    func testRefreshMarksTailscaleOfflineWhenDiscoveryFails() async {
        let model = makeModel(discovery: FailingDiscovery())
        await model.refreshTailscale()
        XCTAssertEqual(model.status, .tailscaleOffline)
        XCTAssertNil(model.tailscaleSelf)
        XCTAssertNil(model.pairingHost)
    }

    func testBeginPairingShowsErrorWhenTailscaleUnavailable() async {
        let model = makeModel(discovery: FailingDiscovery())
        await model.beginPairing()
        XCTAssertNil(model.pairingSession)
        XCTAssertEqual(model.lastError, "Tailscale is not running.")
        XCTAssertNil(model.pairingHost)
    }

    func testWaitingWhenOnlineAndUnpaired() async {
        let model = makeModel(discovery: OnlineDiscovery())
        await model.refreshTailscale()
        XCTAssertEqual(model.status, .waiting)
        XCTAssertEqual(model.pairingHost, "my-mac.tailnet.ts.net")
    }

    func testPauseToggleAndHistoryPush() async {
        let clipboard = MockClipboard()
        clipboard.currentText = "hello"
        let model = makeModel(discovery: OnlineDiscovery(), clipboard: clipboard)
        await model.refreshTailscale()
        model.setAutoSync(false)
        XCTAssertEqual(model.status, .paused)

        await model.pushClipboardNow()
        XCTAssertEqual(model.history.count, 1)
        XCTAssertEqual(model.history.first?.text, "hello")
        XCTAssertEqual(
            model.history.first?.sha256,
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )

        model.clearHistory()
        XCTAssertTrue(model.history.isEmpty)
    }

    func testPairingSessionUsesLocalMagicDNS() async {
        let model = makeModel(discovery: OnlineDiscovery())
        await model.beginPairing()
        XCTAssertEqual(model.pairingSession?.host, "my-mac.tailnet.ts.net")
        XCTAssertEqual(model.pairingSession?.code.count, 6)
        XCTAssertTrue(model.pairingSession?.uri.hasPrefix("macroid://pair?") == true)
    }

    func testUnpairRemovesPeerAndToken() async throws {
        let tokens = InMemoryTokenStore()
        let metadata = InMemoryPeerMetadataStore()
        let model = makeModel(
            discovery: OnlineDiscovery(),
            tokenStore: tokens,
            metadataStore: metadata
        )
        let peerId = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        model.noteSuccessfulPairing(
            deviceId: peerId,
            deviceName: "My Phone",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: "my-phone.tailnet.ts.net"
        )
        XCTAssertEqual(model.pairedPeers.count, 1)
        await model.refreshTailscale()
        XCTAssertEqual(model.status, .connected)

        await model.unpair(model.pairedPeers[0])
        XCTAssertTrue(model.pairedPeers.isEmpty)
        XCTAssertNil(try tokens.token(for: peerId))
    }

    func testQuickActionAllowlistDefaultsToDenyAndPersistsToggle() {
        let settings = InMemorySettingsStore()
        let model = makeModel(discovery: OnlineDiscovery(), settingsStore: settings)
        XCTAssertFalse(model.isActionAllowed(.lockMac))
        XCTAssertFalse(model.isActionAllowed(.openUrl))
        model.setActionAllowed(.pauseMedia, true)
        XCTAssertTrue(model.isActionAllowed(.pauseMedia))
        XCTAssertFalse(model.isActionAllowed(.toggleMute))
        XCTAssertEqual(settings.load().allowedActions, ["pause_media"])
        model.setActionAllowed(.pauseMedia, false)
        XCTAssertTrue(settings.load().allowedActions.isEmpty)
    }

    func testCopyHistoryWritesThroughClipboardSeam() {
        let clipboard = MockClipboard()
        let model = makeModel(discovery: OnlineDiscovery(), clipboard: clipboard)
        let snapshot = ClipboardDigest.snapshot(of: "hello")
        model.handleLocalClipboardChange(snapshot)
        guard let entry = model.history.first else {
            return XCTFail("expected history entry")
        }
        model.copyHistoryItem(entry)
        XCTAssertEqual(clipboard.localCopies.last, "hello")
        XCTAssertTrue(clipboard.written.isEmpty, "history restore must be a local copy")
    }

    func testInboundClipboardUsesApplyInbound() throws {
        let clipboard = MockClipboard()
        let model = makeModel(discovery: OnlineDiscovery(), clipboard: clipboard)
        let update = try ClipboardUpdate.utf8Text("from-phone")
        model.handleInboundClipboard(
            update,
            envelopeId: LowercaseUUID(),
            timestamp: Date(),
            sourceDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        XCTAssertEqual(clipboard.applied.last?.update.text, "from-phone")
        XCTAssertEqual(model.history.first?.text, "from-phone")
    }

    func testUnpairWithoutRunningHostDeletesHostTokenAndStaysGone() async throws {
        let hostTokens = MacroidTransport.InMemoryTokenStore()
        let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
        try await hostTokens.save(
            PairedDevice(
                deviceId: phoneId,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0",
                token: "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
                pairedAt: Date()
            )
        )
        let metadata = InMemoryPeerMetadataStore()
        metadata.save([
            PairedPeer(
                id: phoneId.description,
                deviceName: "My Phone",
                magicDNS: "my-phone.tailnet.ts.net",
                pairedAt: Date()
            )
        ])
        let model = AppModel(
            discovery: FailingDiscovery(),
            clipboard: MockClipboard(),
            pairing: nil,
            server: nil,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: metadata,
            settingsStore: InMemorySettingsStore(),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            hostTokenStore: hostTokens,
            deviceName: "Mac"
        )
        XCTAssertEqual(model.pairedPeers.count, 1)
        let before = try await hostTokens.device(id: phoneId)
        XCTAssertNotNil(before)

        await model.unpair(model.pairedPeers[0])
        XCTAssertTrue(model.pairedPeers.isEmpty)
        let afterUnpair = try await hostTokens.device(id: phoneId)
        XCTAssertNil(afterUnpair)
        let remainingDevices = try await hostTokens.allDevices()
        XCTAssertTrue(remainingDevices.isEmpty)
        XCTAssertNil(model.lastError)

        // A later host start must not resurrect the pairing from leftover tokens.
        let identity = HostIdentity(
            deviceId: LowercaseUUID(string: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa")!,
            deviceName: "My Mac"
        )
        let server = try MacroidServer(
            configuration: .loopbackForTesting(identity: identity),
            tokenStore: hostTokens
        )
        let reloaded = AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: server,
            server: server,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: metadata,
            settingsStore: InMemorySettingsStore(),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            hostTokenStore: hostTokens,
            deviceName: "Mac"
        )
        await reloaded.start()
        XCTAssertTrue(reloaded.pairedPeers.isEmpty)
        let afterReload = try await hostTokens.device(id: phoneId)
        XCTAssertNil(afterReload)
        try await server.stop()
    }

    private func makeModel(
        discovery: any TailscaleDiscovering,
        clipboard: any ClipboardSyncing = MockClipboard(),
        tokenStore: any TokenStoring = InMemoryTokenStore(),
        metadataStore: any PeerMetadataStoring = InMemoryPeerMetadataStore(),
        settingsStore: any SettingsStoring = InMemorySettingsStore(),
        pasteboard: any PasteboardReading = StaticPasteboardReader(text: nil)
    ) -> AppModel {
        AppModel(
            discovery: discovery,
            clipboard: clipboard,
            pairing: nil,
            server: nil,
            tokenStore: tokenStore,
            metadataStore: metadataStore,
            settingsStore: settingsStore,
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: pasteboard,
            deviceName: "Mac"
        )
    }
}
