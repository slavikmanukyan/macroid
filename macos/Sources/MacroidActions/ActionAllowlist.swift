import Foundation
import MacroidProtocol

/// Per-action grant list. Missing entries are denied.
public struct ActionAllowlist: Equatable, Sendable {
    public private(set) var granted: Set<String>

    public init(granted: Set<String> = []) {
        self.granted = Set(granted.filter { QuickAction(rawValue: $0) != nil })
    }

    public static let denyAll = ActionAllowlist()

    public func isAllowed(_ action: QuickAction) -> Bool {
        granted.contains(action.rawValue)
    }

    public func isAllowed(rawAction: String) -> Bool {
        guard let action = QuickAction(rawValue: rawAction) else { return false }
        return isAllowed(action)
    }

    public mutating func setAllowed(_ action: QuickAction, _ allowed: Bool) {
        if allowed {
            granted.insert(action.rawValue)
        } else {
            granted.remove(action.rawValue)
        }
    }

    public var sortedGranted: [String] {
        granted.sorted()
    }
}

public protocol ActionAllowlistStoring: Sendable {
    func load() -> ActionAllowlist
    func save(_ allowlist: ActionAllowlist)
}
