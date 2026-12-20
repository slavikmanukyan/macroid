import XCTest
@testable import MacroidTerminal

final class LiveShellRunnerTests: XCTestCase {
    func testRunsEchoAndCapturesStdout() async throws {
        let runner = LiveShellRunner()
        let box = OutputBox()
        let result = try await runner.run(command: "printf 'hello-macroid\\n'") { stream, text in
            await box.append(stream: stream, text: text)
        }
        XCTAssertFalse(result.stopped)
        XCTAssertEqual(result.exitCode, 0)
        XCTAssertTrue(box.stdout.contains("hello-macroid"))
        XCTAssertFalse(runner.isRunning)
    }

    func testNonZeroExitIsReported() async throws {
        let runner = LiveShellRunner()
        let result = try await runner.run(command: "exit 7") { _, _ in }
        XCTAssertEqual(result.exitCode, 7)
        XCTAssertFalse(result.stopped)
    }

    func testStopTerminatesLongRunningCommand() async throws {
        let runner = LiveShellRunner()
        let task = Task {
            try await runner.run(command: "sleep 30") { _, _ in }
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
        let result = try await runner.run(command: "sleep 30") { _, _ in }
        XCTAssertTrue(result.stopped)
        XCTAssertFalse(runner.isRunning)
    }

    func testStopReturnsPromptlyForShellWithChildProcess() async throws {
        let runner = LiveShellRunner()
        let started = Date()
        let task = Task {
            try await runner.run(command: "sleep 30; echo done") { _, _ in }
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
            _ = try await runner.run(command: "   ") { _, _ in }
            XCTFail("expected invalid command")
        } catch ShellRunnerError.invalidCommand {
            // expected
        } catch {
            XCTFail("unexpected error \(error)")
        }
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
