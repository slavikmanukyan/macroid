import Foundation

#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif

/// Runs a Tailscale CLI command and returns stdout.
public protocol TailscaleCommandRunning: Sendable {
    func run(executable: URL, arguments: [String]) async throws -> Data
}

/// Locates the Tailscale CLI binary.
public protocol TailscaleCLILocating: Sendable {
    func locateExecutable() -> URL?
}

/// Searches common macOS install locations, then `PATH`.
public struct FileSystemTailscaleCLILocator: TailscaleCLILocating {
    public static let wellKnownPaths: [String] = [
        "/Applications/Tailscale.app/Contents/MacOS/Tailscale",
        "/usr/local/bin/tailscale",
        "/opt/homebrew/bin/tailscale"
    ]

    public var pathEnvironment: String?
    public var extraSearchPaths: [String]

    public init(
        pathEnvironment: String? = ProcessInfo.processInfo.environment["PATH"],
        extraSearchPaths: [String] = []
    ) {
        self.pathEnvironment = pathEnvironment
        self.extraSearchPaths = extraSearchPaths
    }

    public func locateExecutable() -> URL? {
        for path in Self.wellKnownPaths + extraSearchPaths {
            if isExecutable(path) {
                return URL(fileURLWithPath: path)
            }
        }
        guard let pathEnvironment, !pathEnvironment.isEmpty else { return nil }
        for directory in pathEnvironment.split(separator: ":") where !directory.isEmpty {
            let candidate = URL(fileURLWithPath: String(directory), isDirectory: true)
                .appendingPathComponent("tailscale")
                .path
            if isExecutable(candidate) {
                return URL(fileURLWithPath: candidate)
            }
        }
        return nil
    }

    private func isExecutable(_ path: String) -> Bool {
        FileManager.default.isExecutableFile(atPath: path)
    }
}

/// Test double that reports a fixed CLI location, or none.
public struct StaticTailscaleCLILocator: TailscaleCLILocating {
    public var executableURL: URL?

    public init(executableURL: URL?) {
        self.executableURL = executableURL
    }

    public func locateExecutable() -> URL? {
        executableURL
    }
}

/// `Process`-backed runner for `tailscale status --json`.
public struct ProcessTailscaleCommandRunner: TailscaleCommandRunning {
    /// Bound on how long a CLI invocation may run before it is terminated.
    public var timeout: TimeInterval

    public init(timeout: TimeInterval = 10) {
        self.timeout = timeout
    }

    public func run(executable: URL, arguments: [String]) async throws -> Data {
        let timeout = self.timeout
        return try await withCheckedThrowingContinuation { continuation in
            DispatchQueue.global(qos: .userInitiated).async {
                continuation.resume(with: Result {
                    try Self.runSync(
                        executable: executable,
                        arguments: arguments,
                        timeout: timeout
                    )
                })
            }
        }
    }

    static func runSync(
        executable: URL,
        arguments: [String],
        timeout: TimeInterval
    ) throws -> Data {
        guard FileManager.default.isExecutableFile(atPath: executable.path) else {
            throw DiscoveryError.tailscaleNotInstalled
        }

        let process = Process()
        process.executableURL = executable
        process.arguments = arguments
        process.environment = cliEnvironment()
        let stdout = Pipe()
        let stderr = Pipe()
        process.standardOutput = stdout
        process.standardError = stderr

        let finished = DispatchSemaphore(value: 0)
        process.terminationHandler = { _ in
            finished.signal()
        }

        do {
            try process.run()
        } catch {
            throw DiscoveryError.tailscaleNotInstalled
        }

        // Drain both pipes while the child is running. Waiting first deadlocks
        // once stdout exceeds the OS pipe buffer (~64 KiB).
        let stdoutDrain = PipeDrain()
        let stderrDrain = PipeDrain()
        let readers = DispatchGroup()
        readers.enter()
        DispatchQueue.global(qos: .userInitiated).async {
            stdoutDrain.data = stdout.fileHandleForReading.readDataToEndOfFile()
            readers.leave()
        }
        readers.enter()
        DispatchQueue.global(qos: .userInitiated).async {
            stderrDrain.data = stderr.fileHandleForReading.readDataToEndOfFile()
            readers.leave()
        }

        let waitResult = finished.wait(timeout: .now() + timeout)
        if waitResult == .timedOut {
            process.terminate()
            if finished.wait(timeout: .now() + 1) == .timedOut, process.isRunning {
                process.interrupt()
                kill(process.processIdentifier, SIGKILL)
                _ = finished.wait(timeout: .now() + 1)
            }
            readers.wait()
            throw DiscoveryError.tailscaleNotRunning
        }

        readers.wait()
        if process.terminationStatus != 0 {
            throw DiscoveryError.tailscaleNotRunning
        }
        return stdoutDrain.data
    }

    /// GUI launches often omit `TERM`/`SHLVL`. The macOS Tailscale binary then
    /// treats `status --json` as a GUI start, prints an error to stdout, and
    /// still exits 0. Force CLI mode so discovery receives JSON.
    static func cliEnvironment(
        base: [String: String] = ProcessInfo.processInfo.environment
    ) -> [String: String] {
        var environment = base
        environment["TAILSCALE_BE_CLI"] = "1"
        if environment["TERM"]?.isEmpty != false {
            environment["TERM"] = "dumb"
        }
        return environment
    }
}

/// Collects pipe bytes off the process-wait thread.
private final class PipeDrain: @unchecked Sendable {
    var data = Data()
}

/// Invokes `tailscale status --json` through an injectable runner and locator.
public struct TailscaleCLIStatusJSONProvider: TailscaleStatusJSONProviding {
    public var executableURL: URL?
    public var commandRunner: any TailscaleCommandRunning
    public var cliLocator: any TailscaleCLILocating

    public init(
        executableURL: URL? = nil,
        commandRunner: any TailscaleCommandRunning = ProcessTailscaleCommandRunner(),
        cliLocator: any TailscaleCLILocating = FileSystemTailscaleCLILocator()
    ) {
        self.executableURL = executableURL
        self.commandRunner = commandRunner
        self.cliLocator = cliLocator
    }

    public func statusJSON() async throws -> Data {
        let executable: URL
        if let executableURL {
            executable = executableURL
        } else if let located = cliLocator.locateExecutable() {
            executable = located
        } else {
            throw DiscoveryError.tailscaleNotInstalled
        }

        do {
            let data = try await commandRunner.run(
                executable: executable,
                arguments: ["status", "--json"]
            )
            guard Self.looksLikeJSONObject(data) else {
                throw DiscoveryError.jsonDecodeFailed
            }
            return data
        } catch let error as DiscoveryError {
            throw error
        } catch {
            throw DiscoveryError.tailscaleNotRunning
        }
    }

    static func looksLikeJSONObject(_ data: Data) -> Bool {
        guard let text = String(data: data, encoding: .utf8) else { return false }
        return text.trimmingCharacters(in: .whitespacesAndNewlines).first == "{"
    }
}
