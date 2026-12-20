import XCTest
@testable import MacroidApp
import MacroidProtocol
import MacroidScreen
import MacroidTransport

@MainActor
final class ScreenViewTests: XCTestCase {
    func testScreenViewDefaultsOffAndDoesNotCapture() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        XCTAssertFalse(model.allowScreenView)
        await model.dispatchScreen(try startEnvelope())

        XCTAssertEqual(capturer.requestCalls, 0)
        XCTAssertEqual(capturer.captureCalls, 0)
        XCTAssertFalse(model.screenStreamActive)
        let status = try XCTUnwrap(sender.envelopes.last)
        let payload = try EnvelopePayload.decode(ScreenStatus.self, from: status)
        XCTAssertEqual(payload.state, .unavailable)
        XCTAssertEqual(payload.reason, "disabled_on_host")
    }

    func testMissingPermissionSendsPermissionRequiredAndDoesNotCapture() async throws {
        let capturer = FakeScreenCapturer(granted: false)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        model.setAllowScreenView(true)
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
        model.setAllowScreenView(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try startEnvelope())

        XCTAssertTrue(model.screenStreamActive)
        XCTAssertEqual(model.menuBarSymbol, "eye.fill")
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

    func testCaptureFailureStopsStreamAndSendsErrorOnce() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        capturer.failAfterCaptures = 1
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        model.setAllowScreenView(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try startEnvelope())
        XCTAssertTrue(model.screenStreamActive)

        try await Task.sleep(nanoseconds: 500_000_000)

        XCTAssertFalse(model.screenStreamActive)
        let errors = try sender.envelopes.compactMap { envelope -> ScreenStatus? in
            guard envelope.type == .screenStatus else { return nil }
            return try EnvelopePayload.decode(ScreenStatus.self, from: envelope)
        }.filter { $0.state == .error }
        XCTAssertEqual(errors.count, 1)
        XCTAssertEqual(errors.first?.reason, "capture_failed")
    }

    func testScreenStartIsIgnoredUntilSessionIsActive() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, sender: sender)
        model.setAllowScreenView(true)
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
            payload: try EnvelopePayload.encode(ScreenStart(maxWidth: 1280, maxFps: 8))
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
