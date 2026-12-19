import XCTest
@testable import MacroidApp
import MacroidProtocol
import MacroidTransport

@MainActor
final class NotificationMirrorTests: XCTestCase {
    func testPostPresentsBannerWhenEnabledAndPeerAdvertisesMirror() async {
        let presenter = FakeMirroredNotificationPresenter()
        let model = makeModel(presenter: presenter)
        model.notePeerCapabilities(DeviceHello.v1Capabilities)
        await model.handleInboundNotificationPost(samplePost(redacted: true))
        XCTAssertEqual(presenter.presented.count, 1)
        XCTAssertEqual(presenter.presented.first?.key, samplePost().key)
        XCTAssertEqual(presenter.presented.first?.body, MacroidConstants.redactedNotificationText)
        XCTAssertEqual(presenter.presented.first?.actions.first?.title, "Reply")
    }

    func testPostIsIgnoredWhenBannersAreDisabled() async {
        let presenter = FakeMirroredNotificationPresenter()
        let model = makeModel(presenter: presenter)
        model.notePeerCapabilities(DeviceHello.v1Capabilities)
        model.setShowMirroredNotifications(false)
        await model.handleInboundNotificationPost(samplePost())
        XCTAssertTrue(presenter.presented.isEmpty)
    }

    func testPostIsIgnoredWhenPeerOmitsNotificationMirror() async {
        let presenter = FakeMirroredNotificationPresenter()
        let model = makeModel(presenter: presenter)
        model.notePeerCapabilities(["clipboard.text", "clipboard.request"])
        await model.handleInboundNotificationPost(samplePost())
        XCTAssertTrue(presenter.presented.isEmpty)
    }

    func testRemoteDismissRemovesBannerWithoutEchoing() async {
        let presenter = FakeMirroredNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        model.notePeerCapabilities(DeviceHello.v1Capabilities)
        await model.handleInboundNotificationPost(samplePost())
        await model.handleInboundNotificationDismiss(NotificationDismiss(key: samplePost().key))
        XCTAssertEqual(presenter.dismissed, [samplePost().key])
        await model.handleMirroredBannerDismissed(samplePost().key)
        XCTAssertTrue(sender.envelopes.filter { $0.type == .notificationDismiss }.isEmpty)
    }

    func testLocalDismissAndActionAreForwardedToAndroid() async {
        let presenter = FakeMirroredNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        model.notePeerCapabilities(DeviceHello.v1Capabilities)
        await model.handleInboundNotificationPost(samplePost())

        await model.handleMirroredBannerAction(
            key: samplePost().key,
            actionId: "0",
            replyText: "On my way"
        )
        await model.handleMirroredBannerDismissed(samplePost().key)

        let types = sender.envelopes.map(\.type)
        XCTAssertTrue(types.contains(.notificationAction))
        XCTAssertTrue(types.contains(.notificationDismiss))
        if let actionEnvelope = sender.envelopes.first(where: { $0.type == .notificationAction }) {
            let payload = try? EnvelopePayload.decode(NotificationActionInvoke.self, from: actionEnvelope)
            XCTAssertEqual(payload?.actionId, "0")
            XCTAssertEqual(payload?.replyText, "On my way")
        } else {
            XCTFail("expected notification.action")
        }
    }

    func testShowMirroredNotificationsDefaultsOnAndPersists() {
        let settings = InMemorySettingsStore()
        let model = makeModel(presenter: FakeMirroredNotificationPresenter(), settings: settings)
        XCTAssertTrue(model.showMirroredNotifications)
        model.setShowMirroredNotifications(false)
        XCTAssertFalse(settings.load().showMirroredNotifications)
    }

    func testV1CapabilitiesIncludeNotificationMirror() {
        XCTAssertTrue(DeviceHello.v1Capabilities.contains(DeviceHello.notificationMirror))
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("clipboard.text"))
    }

    private func samplePost(redacted: Bool = true) -> NotificationPost {
        NotificationPost(
            key: "0|com.example.chat|1|null|10001",
            packageName: "com.example.chat",
            appName: "Example Chat",
            title: "New message",
            text: redacted ? MacroidConstants.redactedNotificationText : "Meet at the cafe at 3",
            redacted: redacted,
            actions: [NotificationAction(id: "0", title: "Reply")]
        )
    }

    private func makeModel(
        presenter: FakeMirroredNotificationPresenter,
        sender: RecordingSender? = nil,
        settings: InMemorySettingsStore = InMemorySettingsStore()
    ) -> AppModel {
        AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: nil,
            server: nil,
            tokenStore: InMemoryTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: settings,
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: sender,
            notificationPresenter: presenter,
            deviceName: "Mac"
        )
    }
}

final class RecordingSender: SessionSending, @unchecked Sendable {
    var envelopes: [AnyEnvelope] = []

    func send(_ envelope: AnyEnvelope) async throws {
        envelopes.append(envelope)
    }

    func send(_ envelope: AnyEnvelope, to deviceId: LowercaseUUID) async throws {
        envelopes.append(envelope)
    }
}
