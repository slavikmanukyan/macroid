import Foundation
import MacroidProtocol

public enum ActionExecutionError: Error, Equatable, Sendable {
    case invalidURL
    case handlerFailed
}

/// Native side effects. Tests inject a fake so CI never locks or mutes the runner.
public protocol ActionExecuting: Sendable {
    func execute(_ action: QuickAction, args: ActionArgs?) throws
}
