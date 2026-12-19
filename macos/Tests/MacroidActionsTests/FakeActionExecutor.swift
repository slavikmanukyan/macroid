import Foundation
import MacroidActions
import MacroidProtocol

final class FakeActionExecutor: ActionExecuting, @unchecked Sendable {
    private let lock = NSLock()
    private(set) var executed: [(QuickAction, ActionArgs?)] = []
    var error: Error?

    func execute(_ action: QuickAction, args: ActionArgs?) throws {
        if let error { throw error }
        lock.lock()
        executed.append((action, args))
        lock.unlock()
    }
}
