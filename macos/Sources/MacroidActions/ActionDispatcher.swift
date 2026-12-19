import Foundation
import MacroidProtocol

/// Validates catalog membership, allowlist grants, and `open_url` arguments
/// before calling [ActionExecuting]. Default policy is deny.
public struct ActionDispatcher: Sendable {
    public var allowlist: ActionAllowlist
    public var executor: any ActionExecuting

    public init(allowlist: ActionAllowlist, executor: any ActionExecuting) {
        self.allowlist = allowlist
        self.executor = executor
    }

    public func handle(_ invoke: ActionInvoke, messageId: LowercaseUUID) -> ActionResult {
        guard let action = invoke.catalogAction else {
            return ActionResult(
                messageId: messageId,
                action: sanitizedActionName(invoke.action),
                status: .unsupported,
                error: "unknown_action"
            )
        }

        if action == .openUrl {
            guard let url = invoke.args?.url, ActionURL.isAllowed(url) else {
                return ActionResult(
                    messageId: messageId,
                    action: action.rawValue,
                    status: .invalidArgument,
                    error: "invalid_url"
                )
            }
        }

        guard allowlist.isAllowed(action) else {
            return ActionResult(
                messageId: messageId,
                action: action.rawValue,
                status: .denied,
                error: "not_allowlisted"
            )
        }

        do {
            try executor.execute(action, args: invoke.args)
            return ActionResult(
                messageId: messageId,
                action: action.rawValue,
                status: .ok
            )
        } catch ActionExecutionError.invalidURL {
            return ActionResult(
                messageId: messageId,
                action: action.rawValue,
                status: .invalidArgument,
                error: "invalid_url"
            )
        } catch {
            return ActionResult(
                messageId: messageId,
                action: action.rawValue,
                status: .failed,
                error: "handler_failed"
            )
        }
    }

    /// Decode failures still produce a correlated result instead of dropping the invoke.
    public func invalidPayload(messageId: LowercaseUUID, action: String = "unknown") -> ActionResult {
        ActionResult(
            messageId: messageId,
            action: sanitizedActionName(action),
            status: .invalidArgument,
            error: "invalid_payload"
        )
    }

    private func sanitizedActionName(_ raw: String) -> String {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        let allowed = CharacterSet(charactersIn: "abcdefghijklmnopqrstuvwxyz0123456789_")
        let filtered = String(trimmed.unicodeScalars.filter { allowed.contains($0) }.prefix(64))
        if filtered.isEmpty || filtered.first?.isNumber == true {
            return "unknown"
        }
        return filtered
    }
}
