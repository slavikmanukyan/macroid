import Foundation
import MacroidProtocol

public enum ShellStreamKind: String, Sendable, Equatable {
    case stdout
    case stderr
}

public struct ShellRunResult: Sendable, Equatable {
    public var exitCode: Int32
    public var stopped: Bool
    public var workingDirectory: String?

    public init(exitCode: Int32, stopped: Bool, workingDirectory: String? = nil) {
        self.exitCode = exitCode
        self.stopped = stopped
        self.workingDirectory = workingDirectory
    }
}

public enum ShellRunnerError: Error, Equatable, Sendable {
    case invalidCommand
    case shellUnavailable
    case busy
}

/// Host-side shell used by the paired phone terminal. Tests inject a fake.
public protocol ShellRunning: AnyObject, Sendable {
    var isRunning: Bool { get }
    /// Clears a previous stop so the next `run` can start. Call before marking a command running.
    func resetStop()
    func run(
        command: String,
        workingDirectory: String,
        onOutput: @escaping @Sendable (ShellStreamKind, String) async -> Void
    ) async throws -> ShellRunResult
    func stop()
}

public enum TerminalPermissionCopy: Sendable {
    public static let disabled =
        "Phone terminal is off. Enable Allow phone terminal in Settings → Terminal so the paired phone can run commands on this Mac."
    public static let enabled = "Phone terminal is enabled. The paired phone can run commands on this Mac."
    public static let running = "The paired phone is running a command on this Mac."
    public static let inheritedPermissions =
        "Commands run as your Mac user and inherit every privacy permission Macroid has, including Screen Recording and Accessibility, even when Allow screen view and Allow screen control are off."
}
