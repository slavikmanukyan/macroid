import XCTest
@testable import MacroidApp
import MacroidControl
import MacroidProtocol
import MacroidScreen
import MacroidTransport

@MainActor
final class ScreenControlTests: XCTestCase {
    func testScreenControlDefaultsOffAndDoesNotInject() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())

        XCTAssertFalse(model.allowScreenControl)
        await model.dispatchScreen(try controlEnvelope(enabled: true))

        XCTAssertEqual(injector.requestCalls, 0)
        XCTAssertTrue(injector.pointerEvents.isEmpty)
        XCTAssertFalse(model.screenControlActive)
        let status = try lastControlStatus(sender)
        XCTAssertEqual(status.state, .unavailable)
        XCTAssertEqual(status.reason, "disabled_on_host")
    }

    func testMissingAccessibilitySendsPermissionRequiredAndDoesNotInject() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: false)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))

        XCTAssertEqual(injector.requestCalls, 1)
        XCTAssertTrue(injector.pointerEvents.isEmpty)
        XCTAssertFalse(model.screenControlActive)
        XCTAssertEqual(model.screenControlStatusMessage, ScreenControlPermissionCopy.missing)
        let status = try lastControlStatus(sender)
        XCTAssertEqual(status.state, .permissionRequired)
        XCTAssertEqual(status.reason, "accessibility_denied")

        await model.dispatchScreen(try controlEnvelope(enabled: true))
        XCTAssertEqual(injector.requestCalls, 1)
        let retry = try lastControlStatus(sender)
        XCTAssertEqual(retry.state, .permissionRequired)
        XCTAssertEqual(retry.reason, "accessibility_denied")
    }

    func testControlRequiresActiveScreenStream() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchScreen(try controlEnvelope(enabled: true))

        XCTAssertTrue(injector.pointerEvents.isEmpty)
        let status = try lastControlStatus(sender)
        XCTAssertEqual(status.state, .unavailable)
        XCTAssertEqual(status.reason, "screen_not_streaming")
    }

    func testGrantedControlInjectsPointerAndKeyOnPairedSession() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))

        XCTAssertTrue(model.screenControlActive)
        XCTAssertEqual(model.menuBarSymbol, "cursorarrow.click")
        let ready = try lastControlStatus(sender)
        XCTAssertEqual(ready.state, .ready)

        await model.dispatchScreen(try pointerEnvelope())
        await model.dispatchScreen(try keyEnvelope())
        XCTAssertEqual(injector.pointerEvents.count, 1)
        XCTAssertEqual(injector.pointerEvents.first?.action, .click)
        XCTAssertEqual(injector.keyEvents.count, 1)
        XCTAssertEqual(injector.keyEvents.first?.key, "Enter")

        await model.dispatchScreen(try controlEnvelope(enabled: false))
        XCTAssertFalse(model.screenControlActive)
        XCTAssertGreaterThanOrEqual(injector.releaseHeldButtonsCalls, 1)
        await model.dispatchScreen(try pointerEnvelope())
        XCTAssertEqual(injector.pointerEvents.count, 1)
    }

    func testStoppingControlReleasesHeldButtonsAfterPointerDown() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))
        await model.dispatchScreen(try pointerEnvelope(action: .down))

        await model.handleSessionEvent(.disconnected(deviceId: phoneId, reason: .peerClosed))
        XCTAssertFalse(model.screenControlActive)
        XCTAssertGreaterThanOrEqual(injector.releaseHeldButtonsCalls, 1)
    }

    func testExcessPointerMovesAreDropped() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))

        await model.dispatchScreen(try pointerEnvelope(action: .move, x: 0.10, y: 0.10))
        await model.dispatchScreen(try pointerEnvelope(action: .move, x: 0.20, y: 0.20))
        XCTAssertEqual(injector.pointerEvents.map(\.action), [.move])
        XCTAssertEqual(injector.pointerEvents.first?.x, 0.10)

        try await Task.sleep(nanoseconds: 40_000_000)
        await model.dispatchScreen(try pointerEnvelope(action: .move, x: 0.30, y: 0.30))
        XCTAssertEqual(injector.pointerEvents.count, 2)
        XCTAssertEqual(injector.pointerEvents.last?.x, 0.30)
    }

    func testStopControlFromHostKeepsViewStream() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))
        XCTAssertTrue(model.screenControlActive)

        model.stopScreenControlFromHost()
        for _ in 0..<50 where model.screenControlActive {
            try await Task.sleep(nanoseconds: 20_000_000)
        }

        XCTAssertTrue(model.screenStreamActive)
        XCTAssertFalse(model.screenControlActive)
        let status = try lastControlStatus(sender)
        XCTAssertEqual(status.state, .stopped)
        await model.dispatchScreen(try pointerEnvelope())
        XCTAssertTrue(injector.pointerEvents.isEmpty)
    }

    func testTurningControlOffStopsInjectionAndKeepsViewStream() async throws {
        let capturer = FakeScreenCapturer(granted: true)
        let injector = FakeInputInjector(granted: true)
        let sender = RecordingSender()
        let model = makeModel(capturer: capturer, injector: injector, sender: sender)
        model.setAllowScreenView(true)
        model.setAllowScreenControl(true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)
        await model.dispatchScreen(try startEnvelope())
        await model.dispatchScreen(try controlEnvelope(enabled: true))
        XCTAssertTrue(model.screenStreamActive)
        XCTAssertTrue(model.screenControlActive)

        model.setAllowScreenControl(false)
        for _ in 0..<50 where model.screenControlActive {
            try await Task.sleep(nanoseconds: 20_000_000)
        }

        XCTAssertTrue(model.screenStreamActive)
        XCTAssertFalse(model.screenControlActive)
        await model.dispatchScreen(try pointerEnvelope())
        XCTAssertTrue(injector.pointerEvents.isEmpty)
    }

    private let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!

    private func startEnvelope() throws -> AnyEnvelope {
        AnyEnvelope(
            type: .screenStart,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(ScreenStart(maxWidth: 1280, maxFps: 8))
        )
    }

    private func controlEnvelope(enabled: Bool) throws -> AnyEnvelope {
        AnyEnvelope(
            type: .screenControl,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(ScreenControl(enabled: enabled))
        )
    }

    private func pointerEnvelope(
        action: ScreenPointerAction = .click,
        x: Double = 0.42,
        y: Double = 0.31
    ) throws -> AnyEnvelope {
        AnyEnvelope(
            type: .screenPointer,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(ScreenPointer(action: action, x: x, y: y, button: .left))
        )
    }

    private func keyEnvelope() throws -> AnyEnvelope {
        AnyEnvelope(
            type: .screenKey,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(ScreenKey(action: .press, key: "Enter"))
        )
    }

    private func lastControlStatus(_ sender: RecordingSender) throws -> ScreenControlStatus {
        let envelope = try XCTUnwrap(sender.envelopes.last(where: { $0.type == .screenControlStatus }))
        return try EnvelopePayload.decode(ScreenControlStatus.self, from: envelope)
    }

    private func makeModel(
        capturer: FakeScreenCapturer,
        injector: FakeInputInjector,
        sender: RecordingSender
    ) -> AppModel {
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
            inputInjector: injector,
            deviceName: "Mac"
        )
    }
}
