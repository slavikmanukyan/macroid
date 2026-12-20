import Foundation
import XCTest
@testable import MacroidApp
import MacroidProtocol
import MacroidTerminal
import MacroidTransport

@MainActor
final class TerminalShellTests: XCTestCase {
    func testDisabledTerminalSendsPermissionRequiredAndDoesNotRun() async throws {
        let runner = FakeShellRunner()
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: false)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "uname -a"))

        XCTAssertEqual(runner.runCalls, 0)
        XCTAssertFalse(model.terminalCommandRunning)
        let status = try XCTUnwrap(sender.envelopes.last)
        XCTAssertEqual(status.type, .terminalStatus)
        let payload = try EnvelopePayload.decode(TerminalStatus.self, from: status)
        XCTAssertEqual(payload.state, .permissionRequired)
        XCTAssertEqual(payload.reason, "terminal_disabled")
    }

    func testEnabledTerminalRunsCommandAndStreamsOutput() async throws {
        let runner = FakeShellRunner()
        runner.stdout = "Darwin\n"
        runner.stderr = "note\n"
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "uname -a"))
        try await waitUntilIdle(model)

        XCTAssertEqual(runner.runCalls, 1)
        XCTAssertEqual(runner.lastCommand, "uname -a")
        XCTAssertTrue(sender.envelopes.contains(where: { $0.type == .terminalOutput }))
        let finished = try XCTUnwrap(sender.envelopes.last(where: { envelope in
            guard envelope.type == .terminalStatus else { return false }
            return (try? EnvelopePayload.decode(TerminalStatus.self, from: envelope).state) == .finished
        }))
        let payload = try EnvelopePayload.decode(TerminalStatus.self, from: finished)
        XCTAssertEqual(payload.exitCode, 0)
        XCTAssertEqual(payload.cwd, FileManager.default.homeDirectoryForCurrentUser.path)
        XCTAssertEqual(runner.lastWorkingDirectory, FileManager.default.homeDirectoryForCurrentUser.path)
        XCTAssertEqual(sender.destinations.last, phoneId)
        XCTAssertFalse(model.terminalCommandRunning)
    }

    func testSessionWorkingDirectoryPersistsUntilDisconnect() async throws {
        let runner = FakeShellRunner()
        runner.nextWorkingDirectory = "/tmp/macroid-session"
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "cd /tmp/macroid-session"))
        try await waitUntilIdle(model)
        runner.nextWorkingDirectory = "/tmp/macroid-session"
        await model.dispatchTerminal(try runEnvelope(command: "pwd"))
        try await waitUntilIdle(model)

        XCTAssertEqual(runner.lastWorkingDirectory, "/tmp/macroid-session")
        let finished = try XCTUnwrap(sender.envelopes.last(where: { envelope in
            guard envelope.type == .terminalStatus else { return false }
            return (try? EnvelopePayload.decode(TerminalStatus.self, from: envelope).state) == .finished
        }))
        XCTAssertEqual(try EnvelopePayload.decode(TerminalStatus.self, from: finished).cwd, "/tmp/macroid-session")

        await model.handleSessionEvent(.disconnected(deviceId: phoneId, reason: .peerClosed))
        runner.nextWorkingDirectory = nil
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        await model.dispatchTerminal(try runEnvelope(command: "pwd"))
        try await waitUntilIdle(model)
        XCTAssertEqual(runner.lastWorkingDirectory, FileManager.default.homeDirectoryForCurrentUser.path)
    }

    func testStopSendsStoppedStatus() async throws {
        let runner = FakeShellRunner()
        runner.holdUntilStop = true
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "sleep 30"))
        try await waitUntilRunning(model)
        XCTAssertEqual(model.terminalCommandText, "sleep 30")
        XCTAssertEqual(model.menuBarSymbol, "terminal.fill")
        await model.dispatchTerminal(
            AnyEnvelope(
                type: .terminalStop,
                sourceDeviceId: phoneId,
                payload: try EnvelopePayload.encode(TerminalStop(commandId: commandId))
            )
        )
        try await waitUntilIdle(model)

        XCTAssertGreaterThanOrEqual(runner.stopCalls, 1)
        let stopped = try XCTUnwrap(sender.envelopes.last(where: { envelope in
            guard envelope.type == .terminalStatus else { return false }
            return (try? EnvelopePayload.decode(TerminalStatus.self, from: envelope).state) == .stopped
        }))
        XCTAssertEqual(try EnvelopePayload.decode(TerminalStatus.self, from: stopped).commandId, commandId)
        XCTAssertNil(model.terminalCommandText)
    }

    func testTerminalRunIsIgnoredUntilSessionIsActive() async throws {
        let runner = FakeShellRunner()
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: true)
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "uname -a"))

        XCTAssertEqual(runner.runCalls, 0)
        XCTAssertTrue(sender.envelopes.isEmpty)
    }

    func testFailedExitSendsFailedStatus() async throws {
        let runner = FakeShellRunner()
        runner.exitCode = 2
        runner.stdout = ""
        runner.stderr = "boom\n"
        let sender = RecordingSender()
        let model = makeModel(runner: runner, sender: sender, allowTerminal: true)
        await model.handleSessionEvent(.connected(deviceId: phoneId))
        model.notePeerCapabilities(DeviceHello.v11Capabilities)

        await model.dispatchTerminal(try runEnvelope(command: "false"))
        try await waitUntilIdle(model)

        let failed = try XCTUnwrap(sender.envelopes.last(where: { envelope in
            guard envelope.type == .terminalStatus else { return false }
            return (try? EnvelopePayload.decode(TerminalStatus.self, from: envelope).state) == .failed
        }))
        XCTAssertEqual(try EnvelopePayload.decode(TerminalStatus.self, from: failed).exitCode, 2)
    }

    private let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
    private let commandId = LowercaseUUID(string: "550e8400-e29b-41d4-a716-446655440401")!

    private func runEnvelope(command: String) throws -> AnyEnvelope {
        AnyEnvelope(
            type: .terminalRun,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(TerminalRun(commandId: commandId, command: command))
        )
    }

    private func makeModel(runner: FakeShellRunner, sender: RecordingSender, allowTerminal: Bool) -> AppModel {
        let settings = AppSettings.default
        var mutable = settings
        mutable.allowPhoneTerminal = allowTerminal
        return AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: nil,
            server: nil,
            tokenStore: InMemoryTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: InMemorySettingsStore(settings: mutable),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: sender,
            shellRunner: runner,
            deviceName: "Mac"
        )
    }

    private func waitUntilRunning(_ model: AppModel) async throws {
        for _ in 0..<50 {
            if model.terminalCommandRunning { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("command did not start")
    }

    private func waitUntilIdle(_ model: AppModel) async throws {
        for _ in 0..<50 {
            if !model.terminalCommandRunning { return }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        XCTFail("command did not finish")
    }
}
