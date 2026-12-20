import Foundation
import MacroidProtocol

/// Runs one command at a time in the user's login shell.
public final class LiveShellRunner: ShellRunning, @unchecked Sendable {
    private let lock = NSLock()
    private var process: Process?
    private var stopRequested = false

    public init() {}

    public var isRunning: Bool {
        withLock { process?.isRunning == true }
    }

    public func resetStop() {
        withLock { stopRequested = false }
    }

    public func run(
        command: String,
        onOutput: @escaping @Sendable (ShellStreamKind, String) async -> Void
    ) async throws -> ShellRunResult {
        let trimmed = command.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty,
              trimmed.count <= MacroidConstants.maxTerminalCommandChars,
              !trimmed.contains("\0")
        else {
            throw ShellRunnerError.invalidCommand
        }

        let start = withLock { () -> (busy: Bool, stopped: Bool) in
            if self.process?.isRunning == true {
                return (true, false)
            }
            return (false, stopRequested)
        }
        if start.busy {
            throw ShellRunnerError.busy
        }
        if start.stopped {
            return ShellRunResult(exitCode: 0, stopped: true)
        }

        let shell = Self.resolvedShell()
        guard FileManager.default.isExecutableFile(atPath: shell.path) else {
            throw ShellRunnerError.shellUnavailable
        }

        let child = Process()
        child.executableURL = shell.url
        child.arguments = shell.arguments(trimmed)
        child.currentDirectoryURL = FileManager.default.homeDirectoryForCurrentUser
        var environment = ProcessInfo.processInfo.environment
        environment["TERM"] = "dumb"
        child.environment = environment

        let stdout = Pipe()
        let stderr = Pipe()
        child.standardOutput = stdout
        child.standardError = stderr
        child.standardInput = FileHandle.nullDevice

        let collector = OutputCollector()
        stdout.fileHandleForReading.readabilityHandler = { handle in
            collector.ingest(handle.availableData, stream: .stdout)
        }
        stderr.fileHandleForReading.readabilityHandler = { handle in
            collector.ingest(handle.availableData, stream: .stderr)
        }

        let exitCode: Int32
        do {
            try child.run()
            let shouldStop = withLock { () -> Bool in
                self.process = child
                return stopRequested
            }
            if shouldStop {
                child.terminate()
            }
        } catch {
            stdout.fileHandleForReading.readabilityHandler = nil
            stderr.fileHandleForReading.readabilityHandler = nil
            throw ShellRunnerError.shellUnavailable
        }

        while child.isRunning {
            for chunk in collector.takeChunks() {
                await onOutput(chunk.stream, chunk.text)
            }
            try await Task.sleep(nanoseconds: 80_000_000)
        }
        exitCode = child.terminationStatus

        stdout.fileHandleForReading.readabilityHandler = nil
        stderr.fileHandleForReading.readabilityHandler = nil
        collector.ingest(stdout.fileHandleForReading.readDataToEndOfFile(), stream: .stdout)
        collector.ingest(stderr.fileHandleForReading.readDataToEndOfFile(), stream: .stderr)
        for chunk in collector.finish() {
            await onOutput(chunk.stream, chunk.text)
        }

        let stopped = withLock { () -> Bool in
            let stopped = stopRequested
            self.process = nil
            return stopped
        }

        return ShellRunResult(exitCode: exitCode, stopped: stopped)
    }

    public func stop() {
        let running = withLock { () -> Process? in
            stopRequested = true
            return process
        }
        guard let running, running.isRunning else { return }
        running.terminate()
        DispatchQueue.global().asyncAfter(deadline: .now() + 1.5) {
            if running.isRunning {
                kill(running.processIdentifier, SIGKILL)
            }
        }
    }

    private static func resolvedShell() -> (path: String, url: URL, arguments: (String) -> [String]) {
        if FileManager.default.isExecutableFile(atPath: "/bin/zsh") {
            return ("/bin/zsh", URL(fileURLWithPath: "/bin/zsh"), { ["-lc", $0] })
        }
        return ("/bin/sh", URL(fileURLWithPath: "/bin/sh"), { ["-c", $0] })
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}

private struct CollectedChunk {
    var stream: ShellStreamKind
    var text: String
}

/// Collects pipe bytes and yields UTF-8 chunks as lines or size caps fill.
private final class OutputCollector: @unchecked Sendable {
    private let lock = NSLock()
    private var stdoutPending = Data()
    private var stderrPending = Data()
    private var chunks: [CollectedChunk] = []
    private var emittedBytes = 0
    private var truncated = false

    func takeChunks() -> [CollectedChunk] {
        lock.lock()
        defer { lock.unlock() }
        let ready = chunks
        chunks.removeAll(keepingCapacity: true)
        return ready
    }

    func ingest(_ data: Data, stream: ShellStreamKind) {
        guard !data.isEmpty else { return }
        lock.lock()
        defer { lock.unlock() }
        if truncated { return }
        switch stream {
        case .stdout:
            stdoutPending.append(data)
        case .stderr:
            stderrPending.append(data)
        }
        drainLocked(stream: stream, flushRemainder: false)
    }

    func finish() -> [CollectedChunk] {
        lock.lock()
        defer { lock.unlock() }
        drainLocked(stream: .stdout, flushRemainder: true)
        drainLocked(stream: .stderr, flushRemainder: true)
        if truncated {
            chunks.append(CollectedChunk(stream: .stderr, text: "[output truncated]\n"))
        }
        return chunks
    }

    private func drainLocked(stream: ShellStreamKind, flushRemainder: Bool) {
        var pending = stream == .stdout ? stdoutPending : stderrPending
        while !pending.isEmpty {
            if let newline = pending.firstIndex(of: 0x0A) {
                let line = pending.prefix(through: newline)
                pending.removeSubrange(...newline)
                appendChunkLocked(stream: stream, data: Data(line))
            } else if pending.count >= MacroidConstants.maxTerminalOutputChunkChars || flushRemainder {
                let take = min(pending.count, MacroidConstants.maxTerminalOutputChunkChars)
                let slice = pending.prefix(take)
                pending.removeSubrange(..<pending.index(pending.startIndex, offsetBy: take))
                appendChunkLocked(stream: stream, data: Data(slice))
            } else {
                break
            }
            if truncated { break }
        }
        if stream == .stdout {
            stdoutPending = pending
        } else {
            stderrPending = pending
        }
    }

    private func appendChunkLocked(stream: ShellStreamKind, data: Data) {
        guard !truncated else { return }
        let remaining = MacroidConstants.maxTerminalOutputBytes - emittedBytes
        guard remaining > 0 else {
            truncated = true
            return
        }
        let slice = data.count > remaining ? data.prefix(remaining) : data[...]
        emittedBytes += slice.count
        if data.count > remaining {
            truncated = true
        }
        var text = String(decoding: slice, as: UTF8.self)
        if text.count > MacroidConstants.maxTerminalOutputChunkChars {
            text = String(text.prefix(MacroidConstants.maxTerminalOutputChunkChars))
        }
        if !text.isEmpty {
            chunks.append(CollectedChunk(stream: stream, text: text))
        }
    }
}
