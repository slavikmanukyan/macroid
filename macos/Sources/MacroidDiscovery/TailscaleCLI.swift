import Foundation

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
    public init() {}

    public func run(executable: URL, arguments: [String]) async throws -> Data {
        try await withCheckedThrowingContinuation { continuation in
            DispatchQueue.global(qos: .userInitiated).async {
                continuation.resume(with: Result {
                    try Self.runSync(executable: executable, arguments: arguments)
                })
            }
        }
    }

    private static func runSync(executable: URL, arguments: [String]) throws -> Data {
        guard FileManager.default.isExecutableFile(atPath: executable.path) else {
            throw DiscoveryError.tailscaleNotInstalled
        }

        let process = Process()
        process.executableURL = executable
        process.arguments = arguments
        let stdout = Pipe()
        let stderr = Pipe()
        process.standardOutput = stdout
        process.standardError = stderr

        do {
            try process.run()
        } catch {
            throw DiscoveryError.tailscaleNotInstalled
        }
        process.waitUntilExit()

        let data = stdout.fileHandleForReading.readDataToEndOfFile()
        if process.terminationStatus != 0 {
            throw DiscoveryError.tailscaleNotRunning
        }
        return data
    }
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
            return try await commandRunner.run(
                executable: executable,
                arguments: ["status", "--json"]
            )
        } catch let error as DiscoveryError {
            throw error
        } catch {
            throw DiscoveryError.tailscaleNotRunning
        }
    }
}