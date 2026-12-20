import Foundation
import XCTest
@testable import MacroidTerminal

final class LiveShellRunnerTests: XCTestCase {
    private let home = FileManager.default.homeDirectoryForCurrentUser.path

    func testRunsEchoAndCapturesStdout() async throws {
        let runner = LiveShellRunner()
        let box = OutputBox()
        let result = try await runner.run(command: "printf 'hello-macroid\\n'", workingDirectory: home) { stream, text in
            await box.append(stream: stream, text: text)
        }
        XCTAssertFalse(result.stopped)
        XCTAssertEqual(result.exitCode, 0)
        XCTAssertTrue(box.stdout.contains("hello-macroid"))
        XCTAssertFalse(runner.isRunning)
        XCTAssertEqual(result.workingDirectory, home)
    }

    func testNonZeroExitIsReported() async throws {
        let runner = LiveShellRunner()
        let result = try await runner.run(command: "exit 7", workingDirectory: home) { _, _ in }
        XCTAssertEqual(result.exitCode, 7)
        XCTAssertFalse(result.stopped)
    }

    func testStopTerminatesLongRunningCommand() async throws {
        let runner = LiveShellRunner()
        let task = Task {
            try await runner.run(command: "sleep 30", workingDirectory: home) { _, _ in }
        }
        try await Task.sleep(nanoseconds: 300_000_000)
        runner.stop()
        let result = try await task.value
        XCTAssertTrue(result.stopped)
        XCTAssertFalse(runner.isRunning)
    }

    func testStopBeforeRunStartsReturnsStopped() async throws {
        let runner = LiveShellRunner()
        runner.resetStop()
        runner.stop()
        let result = try await runner.run(command: "sleep 30", workingDirectory: home) { _, _ in }
        XCTAssertTrue(result.stopped)
        XCTAssertFalse(runner.isRunning)
    }

    func testStopReturnsPromptlyForShellWithChildProcess() async throws {
        let runner = LiveShellRunner()
        let started = Date()
        let task = Task {
            try await runner.run(command: "sleep 30; echo done", workingDirectory: home) { _, _ in }
        }
        try await Task.sleep(nanoseconds: 300_000_000)
        runner.stop()
        let result = try await task.value
        XCTAssertTrue(result.stopped)
        XCTAssertFalse(runner.isRunning)
        XCTAssertLessThan(Date().timeIntervalSince(started), 3)
    }

    func testRejectsEmptyCommand() async {
        let runner = LiveShellRunner()
        do {
            _ = try await runner.run(command: "   ", workingDirectory: home) { _, _ in }
            XCTFail("expected invalid command")
        } catch ShellRunnerError.invalidCommand {
            // expected
        } catch {
            XCTFail("unexpected error \(error)")
        }
    }

    func testWorkingDirectoryPersistsAcrossCommands() async throws {
        let runner = LiveShellRunner()
        let first = try await runner.run(command: "cd /tmp", workingDirectory: home) { _, _ in }
        XCTAssertEqual(first.exitCode, 0)
        let reported = try XCTUnwrap(first.workingDirectory)
        XCTAssertTrue(reported.hasSuffix("/tmp") || reported.hasSuffix("/private/tmp"))

        let box = OutputBox()
        let second = try await runner.run(command: "pwd -P", workingDirectory: reported) { stream, text in
            await box.append(stream: stream, text: text)
        }
        XCTAssertEqual(second.exitCode, 0)
        XCTAssertTrue(box.stdout.contains(reported))
        XCTAssertEqual(second.workingDirectory, reported)
    }

    func testCommandCannotWriteWorkingDirectoryPipe() async throws {
        let runner = LiveShellRunner()
        let result = try await runner.run(command: "printf '/tmp\\n' >&3", workingDirectory: home) { _, _ in }
        let reported = try XCTUnwrap(result.workingDirectory)
        XCTAssertEqual(reported, home)
        XCTAssertFalse(reported.hasSuffix("/tmp") || reported.hasSuffix("/private/tmp"))
    }

    func testDaemonLeavingProcessGroupDoesNotBlockWorkingDirectoryRead() async throws {
        let runner = LiveShellRunner()
        let started = Date()
        let result = try await runner.run(
            command: "python3 -c 'import os,time\nif os.fork()>0: os._exit(0)\nos.setsid(); time.sleep(8)'",
            workingDirectory: home
        ) { _, _ in }
        XCTAssertEqual(result.exitCode, 0)
        XCTAssertEqual(result.workingDirectory, home)
        XCTAssertLessThan(Date().timeIntervalSince(started), 4)
        XCTAssertFalse(runner.isRunning)
    }
}

private final class OutputBox: @unchecked Sendable {
    private let lock = NSLock()
    private(set) var stdout = ""
    private(set) var stderr = ""

    func append(stream: ShellStreamKind, text: String) async {
        withLock {
            switch stream {
            case .stdout: stdout += text
            case .stderr: stderr += text
            }
        }
    }

    private func withLock(_ body: () -> Void) {
        lock.lock()
        defer { lock.unlock() }
        body()
    }
}
