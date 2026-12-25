import XCTest
@testable import MacroidApp
import MacroidClipboard
import MacroidDiscovery
import MacroidProtocol
import MacroidScreen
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

    func testStartDefersNotificationAuthorizationUntilPaired() async {
        let presenter = FakeMirroredNotificationPresenter()
        let model = makeModel(discovery: OnlineDiscovery(), notificationPresenter: presenter)
        await model.start()
        XCTAssertTrue(model.pairedPeers.isEmpty)
        XCTAssertFalse(presenter.authorizationRequested)

        model.setShowMirroredNotifications(true)
        XCTAssertFalse(presenter.authorizationRequested)

        model.noteSuccessfulPairing(
            deviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            deviceName: "Pixel",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: "my-phone.tailnet.ts.net"
        )
        await model.requestNotificationAuthorizationIfNeeded()
        XCTAssertEqual(model.justPairedDeviceName, "Pixel")
        XCTAssertTrue(presenter.authorizationRequested)
    }

    func testStartRequestsNotificationAuthorizationWhenAlreadyPaired() async {
        let presenter = FakeMirroredNotificationPresenter()
        let metadata = InMemoryPeerMetadataStore()
        metadata.save([
            PairedPeer(
                id: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
                deviceName: "Pixel",
                magicDNS: "my-phone.tailnet.ts.net",
                pairedAt: Date()
            )
        ])
        let model = makeModel(
            discovery: OnlineDiscovery(),
            metadataStore: metadata,
            notificationPresenter: presenter
        )
        await model.start()
        XCTAssertFalse(model.pairedPeers.isEmpty)
        XCTAssertTrue(presenter.authorizationRequested)
    }

    func testJustPairedDeviceNameClearsOnAcknowledgeAndCancel() async {
        let model = makeModel(discovery: OnlineDiscovery())
        model.noteSuccessfulPairing(
            deviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            deviceName: "Pixel",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: nil
        )
        XCTAssertEqual(model.justPairedDeviceName, "Pixel")
        XCTAssertNil(model.pairingSession)
        model.acknowledgePairingSuccess()
        XCTAssertNil(model.justPairedDeviceName)

        model.noteSuccessfulPairing(
            deviceId: "cccccccc-cccc-4ccc-8ccc-cccccccccccc",
            deviceName: "Galaxy",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: nil
        )
        XCTAssertEqual(model.justPairedDeviceName, "Galaxy")
        model.cancelPairing()
        XCTAssertNil(model.justPairedDeviceName)
    }

    func testExpiredPairingKeepsSessionForRegenerate() async {
        let model = makeModel(discovery: OnlineDiscovery())
        await model.beginPairing()
        XCTAssertNotNil(model.pairingSession)
        await model.expirePairingSession()
        XCTAssertNotNil(model.pairingSession)
        XCTAssertTrue(model.pairingSessionExpired)
        XCTAssertEqual(model.lastActionMessage, "Pairing code expired. Generate a new one.")
    }

    func testPairingInvalidationAndLockoutEventsSurfaceNoticeAndClearOnRegenerate() async {
        let model = makeModel(discovery: OnlineDiscovery())
        await model.beginPairing()
        XCTAssertNotNil(model.pairingSession)
        XCTAssertFalse(model.pairingSessionExpired)
        XCTAssertNil(model.pairingNotice)

        model.handlePairingEvent(.codeInvalidated(reason: .alreadyPaired))
        XCTAssertTrue(model.pairingSessionExpired)
        XCTAssertTrue(model.pairingNotice?.contains("already paired") == true)
        XCTAssertNil(model.pairingLockoutUntil)

        model.handlePairingEvent(.rateLimited(retryAfterSeconds: 180))
        XCTAssertTrue(model.pairingSessionExpired)
        XCTAssertNotNil(model.pairingLockoutUntil)
        XCTAssertTrue(model.pairingNotice?.contains("locked") == true)

        await model.regeneratePairingCode()
        XCTAssertFalse(model.pairingSessionExpired)
        XCTAssertNil(model.pairingNotice)
        XCTAssertNil(model.pairingLockoutUntil)
    }

    func testSessionConnectDuringPairingSetsJustPairedDeviceName() async {
        let model = makeModel(discovery: OnlineDiscovery())
        await model.beginPairing()
        XCTAssertNotNil(model.pairingSession)
        await model.handleSessionEvent(
            .connected(deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!)
        )
        XCTAssertNil(model.pairingSession)
        XCTAssertEqual(model.justPairedDeviceName, "Android phone")
    }

    func testReconnectAfterExpiredPairingDoesNotCelebrate() async {
        let model = makeModel(discovery: OnlineDiscovery())
        model.noteSuccessfulPairing(
            deviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            deviceName: "Pixel",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: nil
        )
        model.acknowledgePairingSuccess()
        await model.beginPairing()
        await model.expirePairingSession()
        XCTAssertNotNil(model.pairingSession)
        XCTAssertTrue(model.pairingSessionExpired)

        await model.handleSessionEvent(
            .reconnected(deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!)
        )
        XCTAssertNil(model.justPairedDeviceName)
        XCTAssertNotNil(model.pairingSession)
        XCTAssertTrue(model.pairingSessionExpired)
    }

    func testUnpairClearsJustPairedDeviceName() async {
        let model = makeModel(discovery: OnlineDiscovery())
        model.noteSuccessfulPairing(
            deviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
            deviceName: "Pixel",
            token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"),
            magicDNS: nil
        )
        XCTAssertEqual(model.justPairedDeviceName, "Pixel")
        await model.unpair(model.pairedPeers[0])
        XCTAssertNil(model.justPairedDeviceName)
        XCTAssertTrue(model.pairedPeers.isEmpty)
    }

    func testEnablingMirroringWhilePairedRequestsNotificationAuthorization() async {
        let presenter = FakeMirroredNotificationPresenter()
        let settings = InMemorySettingsStore(
            settings: AppSettings(
                autoSync: true,
                serverPort: 17490,
                launchAtLogin: false,
                showMirroredNotifications: false,
                syncMedia: true,
                maxImageBytes: 8_388_608,
                maxImageDimension: 4096,
                allowedActions: [],
                allowScreenView: false,
                allowPhoneTerminal: false,
                allowScreenControl: false
            )
        )
        let metadata = InMemoryPeerMetadataStore()
        metadata.save([
            PairedPeer(
                id: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb",
                deviceName: "Pixel",
                magicDNS: nil,
                pairedAt: Date()
            )
        ])
        let model = makeModel(
            discovery: OnlineDiscovery(),
            metadataStore: metadata,
            settingsStore: settings,
            notificationPresenter: presenter
        )
        await model.start()
        XCTAssertFalse(presenter.authorizationRequested)
        model.setShowMirroredNotifications(true)
        await model.requestNotificationAuthorizationIfNeeded()
        XCTAssertTrue(presenter.authorizationRequested)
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
        pasteboard: any PasteboardReading = StaticPasteboardReader(text: nil),
        notificationPresenter: (any MirroredNotificationPresenting)? = nil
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
            notificationPresenter: notificationPresenter,
            screenCapturer: FakeScreenCapturer(granted: true),
            deviceName: "Mac"
        )
    }
}
