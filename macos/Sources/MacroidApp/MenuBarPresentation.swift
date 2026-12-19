import Foundation
import MacroidProtocol

/// Pure helpers for the menu-bar popover so layout decisions stay unit-testable.
enum MenuBarPresentation {
    struct InlineStatus: Equatable {
        var text: String
        var isError: Bool
    }

    /// Prefer errors, then the latest clipboard/file action, then quick-action feedback.
    static func inlineStatus(
        lastError: String?,
        lastActionMessage: String?,
        lastQuickActionMessage: String?
    ) -> InlineStatus? {
        if let lastError, !lastError.isEmpty {
            return InlineStatus(text: lastError, isError: true)
        }
        if let lastActionMessage, !lastActionMessage.isEmpty {
            return InlineStatus(text: lastActionMessage, isError: false)
        }
        if let lastQuickActionMessage, !lastQuickActionMessage.isEmpty {
            return InlineStatus(text: lastQuickActionMessage, isError: false)
        }
        return nil
    }

    /// One-line allowlist summary. `nil` when every remote action is denied.
    static func quickActionsSummary(grantedDisplayNames: [String]) -> String? {
        let names = grantedDisplayNames.filter { !$0.isEmpty }
        guard !names.isEmpty else { return nil }
        return "Allowed: " + names.joined(separator: " · ")
    }

    static func pairingIsPrimaryAction(hasPairedPeer: Bool) -> Bool {
        !hasPairedPeer
    }
}
