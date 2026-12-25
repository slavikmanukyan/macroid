import Darwin
import Foundation
import MacroidProtocol

/// Runs one command at a time in the user's login shell.
public final class LiveShellRunner: ShellRunning, @unchecked Sendable {
    private let lock = NSLock()
    private var processGroup: pid_t = 0
    private var sessionActive = false
    private var stopRequested = false

    public init() {}

    public var isRunning: Bool {
        withLock { sessionActive }
    }

    public func resetStop() {
        withLock { stopRequested = false }
    }

    public func run(
        command: String,
        workingDirectory: String,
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
            if sessionActive {
                return (true, false)
            }
            sessionActive = true
            return (false, stopRequested)
        }
        if start.busy {
            throw ShellRunnerError.busy
        }
        if start.stopped {
            withLock { sessionActive = false }
            return ShellRunResult(exitCode: 0, stopped: true, workingDirectory: workingDirectory)
        }

        let shell = Self.resolvedShell()
        guard FileManager.default.isExecutableFile(atPath: shell.path) else {
            withLock { sessionActive = false }
            throw ShellRunnerError.shellUnavailable
        }

        let stdout = Pipe()
        let stderr = Pipe()
        let cwdPipe = Pipe()
        let collector = OutputCollector()
        let pipeState = PipeEOFState()
        stdout.fileHandleForReading.readabilityHandler = { handle in
            let data = handle.availableData
            if data.isEmpty {
                pipeState.markStdoutEOF()
                handle.readabilityHandler = nil
            } else {
                collector.ingest(data, stream: .stdout)
            }
        }
        stderr.fileHandleForReading.readabilityHandler = { handle in
            let data = handle.availableData
            if data.isEmpty {
                pipeState.markStderrEOF()
                handle.readabilityHandler = nil
            } else {
                collector.ingest(data, stream: .stderr)
            }
        }

        let pid: pid_t
        do {
            pid = try Self.spawnLoginShell(
                path: shell.path,
                arguments: shell.arguments(trimmed),
                workingDirectory: workingDirectory,
                stdout: stdout,
                stderr: stderr,
                cwdPipe: cwdPipe
            )
        } catch {
            stdout.fileHandleForReading.readabilityHandler = nil
            stderr.fileHandleForReading.readabilityHandler = nil
            try? cwdPipe.fileHandleForWriting.close()
            try? cwdPipe.fileHandleForReading.close()
            withLock { sessionActive = false }
            throw ShellRunnerError.shellUnavailable
        }

        try? stdout.fileHandleForWriting.close()
        try? stderr.fileHandleForWriting.close()
        try? cwdPipe.fileHandleForWriting.close()

        let shouldStop = withLock { () -> Bool in
            processGroup = pid
            return stopRequested
        }
        if shouldStop {
            signalGroup(pid, SIGTERM)
            scheduleKill(pid)
        }

        var status: Int32 = 0
        while true {
            let waited = waitpid(pid, &status, WNOHANG)
            for chunk in collector.takeChunks() {
                await onOutput(chunk.stream, chunk.text)
            }
            if waited == pid || waited == -1 {
                break
            }
            try await Task.sleep(nanoseconds: 80_000_000)
        }
        let exitCode = Self.exitCode(from: status)

        let drainDeadline = Date().addingTimeInterval(0.5)
        while Date() < drainDeadline && !pipeState.bothEnded {
            for chunk in collector.takeChunks() {
                await onOutput(chunk.stream, chunk.text)
            }
            try await Task.sleep(nanoseconds: 20_000_000)
        }
        if !pipeState.bothEnded || Self.groupIsAlive(pid) {
            signalGroup(pid, SIGTERM)
            try await Task.sleep(nanoseconds: 150_000_000)
            if Self.groupIsAlive(pid) {
                signalGroup(pid, SIGKILL)
            }
            let killDeadline = Date().addingTimeInterval(0.4)
            while Date() < killDeadline && !pipeState.bothEnded {
                for chunk in collector.takeChunks() {
                    await onOutput(chunk.stream, chunk.text)
                }
                try await Task.sleep(nanoseconds: 20_000_000)
            }
            if !pipeState.bothEnded {
                collector.markTruncated()
            }
        }

        stdout.fileHandleForReading.readabilityHandler = nil
        stderr.fileHandleForReading.readabilityHandler = nil
        try? stdout.fileHandleForReading.close()
        try? stderr.fileHandleForReading.close()
        let reportedCwd = Self.readWorkingDirectory(from: cwdPipe) ?? workingDirectory
        try? cwdPipe.fileHandleForReading.close()
        for chunk in collector.finish() {
            await onOutput(chunk.stream, chunk.text)
        }

        let stopped = withLock { () -> Bool in
            let stopped = stopRequested
            processGroup = 0
            sessionActive = false
            return stopped
        }

        return ShellRunResult(exitCode: exitCode, stopped: stopped, workingDirectory: reportedCwd)
    }

    public func stop() {
        let group = withLock { () -> pid_t in
            stopRequested = true
            return processGroup
        }
        guard group > 0 else { return }
        signalGroup(group, SIGTERM)
        scheduleKill(group)
    }

    private func scheduleKill(_ group: pid_t) {
        DispatchQueue.global().asyncAfter(deadline: .now() + 1.5) { [weak self] in
            guard let self else { return }
            let current = self.withLock { self.processGroup }
            if current == group {
                self.signalGroup(group, SIGKILL)
            }
        }
    }

    private func signalGroup(_ group: pid_t, _ signal: Int32) {
        guard group > 0 else { return }
        kill(-group, signal)
    }

    private static func groupIsAlive(_ group: pid_t) -> Bool {
        group > 0 && kill(-group, 0) == 0
    }

    private static func spawnLoginShell(
        path: String,
        arguments: [String],
        workingDirectory: String,
        stdout: Pipe,
        stderr: Pipe,
        cwdPipe: Pipe
    ) throws -> pid_t {
        var fileActions: posix_spawn_file_actions_t? = nil
        var attr: posix_spawnattr_t? = nil
        guard posix_spawn_file_actions_init(&fileActions) == 0 else {
            throw ShellRunnerError.shellUnavailable
        }
        defer { posix_spawn_file_actions_destroy(&fileActions) }
        guard posix_spawnattr_init(&attr) == 0 else {
            throw ShellRunnerError.shellUnavailable
        }
        defer { posix_spawnattr_destroy(&attr) }

        posix_spawnattr_setflags(&attr, Int16(POSIX_SPAWN_SETPGROUP))
        posix_spawnattr_setpgroup(&attr, 0)

        let stdin = open("/dev/null", O_RDONLY)
        guard stdin >= 0 else { throw ShellRunnerError.shellUnavailable }
        defer { close(stdin) }

        // Close these first. One of them can be descriptor 3, and closing it after the
        // working directory pipe is put there would lose the reported directory.
        posix_spawn_file_actions_addclose(&fileActions, stdout.fileHandleForReading.fileDescriptor)
        posix_spawn_file_actions_addclose(&fileActions, stderr.fileHandleForReading.fileDescriptor)
        posix_spawn_file_actions_addclose(&fileActions, cwdPipe.fileHandleForReading.fileDescriptor)

        posix_spawn_file_actions_adddup2(&fileActions, stdin, STDIN_FILENO)
        posix_spawn_file_actions_adddup2(
            &fileActions,
            stdout.fileHandleForWriting.fileDescriptor,
            STDOUT_FILENO
        )
        posix_spawn_file_actions_adddup2(
            &fileActions,
            stderr.fileHandleForWriting.fileDescriptor,
            STDERR_FILENO
        )
        posix_spawn_file_actions_adddup2(
            &fileActions,
            cwdPipe.fileHandleForWriting.fileDescriptor,
            3
        )

        let startDirectory = Self.existingDirectory(workingDirectory)
        _ = startDirectory.withCString { posix_spawn_file_actions_addchdir_np(&fileActions, $0) }

        var environment = ProcessInfo.processInfo.environment
        environment["TERM"] = "dumb"
        environment["MACROID_TERMINAL_CWD"] = startDirectory
        if arguments.count >= 2 {
            environment["MACROID_TERMINAL_COMMAND"] = arguments[1]
        }
        let envPairs = environment.map { "\($0.key)=\($0.value)" }
        let argv = [path] + Self.sessionArguments(shellArguments: arguments)

        var pid: pid_t = 0
        let spawned = withCStringArray(argv) { argvPointer in
            withCStringArray(envPairs) { envPointer in
                path.withCString { pathPointer in
                    posix_spawn(&pid, pathPointer, &fileActions, &attr, argvPointer, envPointer)
                }
            }
        }
        guard spawned == 0, pid > 0 else {
            throw ShellRunnerError.shellUnavailable
        }
        return pid
    }

    private static func withCStringArray<T>(
        _ strings: [String],
        _ body: (UnsafeMutablePointer<UnsafeMutablePointer<CChar>?>) throws -> T
    ) rethrows -> T {
        var pointers: [UnsafeMutablePointer<CChar>?] = strings.map { strdup($0) }
        pointers.append(nil)
        defer {
            for pointer in pointers {
                free(pointer)
            }
        }
        return try pointers.withUnsafeMutableBufferPointer { buffer in
            try body(buffer.baseAddress!)
        }
    }

    private static func exitCode(from status: Int32) -> Int32 {
        let signal = status & 0x7f
        if signal == 0 {
            return (status >> 8) & 0xff
        }
        if signal != 0x7f {
            return 128 + signal
        }
        return 1
    }

    private static func resolvedShell() -> (path: String, arguments: (String) -> [String]) {
        if FileManager.default.isExecutableFile(atPath: "/bin/zsh") {
            return ("/bin/zsh", { ["-lc", $0] })
        }
        return ("/bin/sh", { ["-c", $0] })
    }

    private static func sessionArguments(shellArguments: [String]) -> [String] {
        let flag = shellArguments.first ?? "-c"
        let script = """
        cwd="${MACROID_TERMINAL_CWD:-$HOME}"
        cd -- "$cwd" || cd -- "$HOME" || exit 1
        eval "$MACROID_TERMINAL_COMMAND" 3>&-
        macroid_status=$?
        pwd -P >&3
        exit $macroid_status
        """
        return [flag, script]
    }

    private static func existingDirectory(_ path: String) -> String {
        var isDirectory: ObjCBool = false
        if FileManager.default.fileExists(atPath: path, isDirectory: &isDirectory), isDirectory.boolValue {
            return path
        }
        return FileManager.default.homeDirectoryForCurrentUser.path
    }

    private static func readWorkingDirectory(from pipe: Pipe, timeout: TimeInterval = 0.5) -> String? {
        let fd = pipe.fileHandleForReading.fileDescriptor
        let flags = fcntl(fd, F_GETFL)
        if flags >= 0 {
            _ = fcntl(fd, F_SETFL, flags | O_NONBLOCK)
        }
        var data = Data()
        let deadline = Date().addingTimeInterval(timeout)
        var buffer = [UInt8](repeating: 0, count: 1024)
        while Date() < deadline && data.count <= MacroidConstants.maxTerminalCommandChars {
            var descriptor = pollfd(fd: fd, events: Int16(POLLIN), revents: 0)
            let remainingMs = Int32(max(1, deadline.timeIntervalSinceNow * 1000))
            let ready = poll(&descriptor, 1, remainingMs)
            if ready == 0 {
                break
            }
            if ready < 0 {
                if errno == EINTR { continue }
                break
            }
            let count = buffer.withUnsafeMutableBytes { raw -> Int in
                guard let base = raw.baseAddress else { return -1 }
                return read(fd, base, raw.count)
            }
            if count > 0 {
                data.append(contentsOf: buffer.prefix(count))
                continue
            }
            if count == 0 {
                break
            }
            if errno == EINTR || errno == EAGAIN || errno == EWOULDBLOCK {
                continue
            }
            break
        }
        let text = String(decoding: data, as: UTF8.self)
            .trimmingCharacters(in: .whitespacesAndNewlines)
        guard !text.isEmpty, text.count <= MacroidConstants.maxTerminalCommandChars else { return nil }
        return text
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}

private final class PipeEOFState: @unchecked Sendable {
    private let lock = NSLock()
    private var stdoutEnded = false
    private var stderrEnded = false

    var bothEnded: Bool {
        lock.lock()
        defer { lock.unlock() }
        return stdoutEnded && stderrEnded
    }

    func markStdoutEOF() {
        lock.lock()
        stdoutEnded = true
        lock.unlock()
    }

    func markStderrEOF() {
        lock.lock()
        stderrEnded = true
        lock.unlock()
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
        let ready = Self.coalesce(chunks)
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

    func markTruncated() {
        lock.lock()
        truncated = true
        lock.unlock()
    }

    func finish() -> [CollectedChunk] {
        lock.lock()
        defer { lock.unlock() }
        drainLocked(stream: .stdout, flushRemainder: true)
        drainLocked(stream: .stderr, flushRemainder: true)
        if truncated {
            chunks.append(CollectedChunk(stream: .stderr, text: "[output truncated]\n"))
        }
        let ready = Self.coalesce(chunks)
        chunks.removeAll(keepingCapacity: true)
        return ready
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

    private static func coalesce(_ chunks: [CollectedChunk]) -> [CollectedChunk] {
        var merged: [CollectedChunk] = []
        for chunk in chunks {
            if var last = merged.last,
               last.stream == chunk.stream,
               last.text.count + chunk.text.count <= MacroidConstants.maxTerminalOutputChunkChars
            {
                last.text += chunk.text
                merged[merged.count - 1] = last
            } else {
                merged.append(chunk)
            }
        }
        return merged
    }
}
