import XCTest
@testable import MacroidApp
import MacroidProtocol
import MacroidScreen
import MacroidTransport

@MainActor
final class ScreenViewTests: XCTestCase {
    func testMissingPermissionSendsPermissionRequiredAndDoesNotCapture() async throws {
        let capturer = FakeScreenCapturer(granted: false)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try startEnvelope())

        XCTAssertEqual(capturer.requestCalls, 1)
        XCTAssertEqual(capturer.captureCalls, 0)
        XCTAssertFalse(model.screenRecordingGranted)
        XCTAssertEqual(model.screenViewStatusMessage, ScreenCapturePermissionCopy.missing)
        let status = try XCTUnwrap(sender.envelopes.last)
        XCTAssertEqual(status.type, .screenStatus)
        let payload = try EnvelopePayload.decode(ScreenStatus.self, from: status)
        XCTAssertEqual(payload.state, .permissionRequired)
        XCTAssertEqual(payload.reason, "screen_recording_denied")
    }

    func testGrantedPermissionStreamsJPEGFrameOnPairedSession() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try startEnvelope())

        XCTAssertTrue(model.screenStreamActive)
        XCTAssertGreaterThanOrEqual(capturer.captureCalls, 1)
        XCTAssertTrue(sender.envelopes.contains(where: { $0.type == .screenStatus }))
        let frameEnvelope = try XCTUnwrap(sender.envelopes.first(where: { $0.type == .screenFrame }))
        let frame = try EnvelopePayload.decode(ScreenFrame.self, from: frameEnvelope)
        XCTAssertEqual(try frame.decodedJPEG(), capturer.jpeg)
        XCTAssertEqual(sender.destinations.last, phoneId)

        await model.dispatchScreen(
            AnyEnvelope(type: .screenStop, sourceDeviceId: phoneId, payload: .object([:]))
        )
        XCTAssertFalse(model.screenStreamActive)
    }

    func testScreenStartIsIgnoredUntilSessionIsActive() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try startEnvelope())

        XCTAssertEqual(capturer.captureCalls, 0)
        XCTAssertTrue(sender.envelopes.isEmpty)
        XCTAssertFalse(model.screenStreamActive)
    }

    private let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!

    private func startEnvelope() throws -> AnyEnvelope {
        AnyEnvelope(
            type: .screenStart,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(ScreenStart(maxWidth: 1280, maxFps: 3))
        )
    }

    private func makeModel(capturer: FakeScreenCapturer, sender: RecordingSender) -> AppModel {
        AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: nil,
            server: nil,
            tokenStore: InMemoryTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: InMemorySettingsStore(),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: sender,
            screenCapturer: capturer,
            deviceName: "Mac"
        )
    }
}
