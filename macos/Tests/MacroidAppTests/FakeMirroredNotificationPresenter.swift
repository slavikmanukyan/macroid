import Foundation
@testable import MacroidApp
import MacroidProtocol

final class FakeMirroredNotificationPresenter: MirroredNotificationPresenting, @unchecked Sendable {
    var onAction: (@Sendable (String, String, String?) -> Void)?
    var onDismiss: (@Sendable (String) -> Void)?
    var presented: [MirroredNotification] = []
    var dismissed: [String] = []
    var authorizationRequested = false

    func requestAuthorization() async {
        authorizationRequested = true
    }

    func present(_ notification: MirroredNotification) async {
        presented.append(notification)
    }

    func dismiss(key: String) async {
        dismissed.append(key)
    }

    func simulateUserDismiss(_ key: String) {
        onDismiss?(key)
    }

    func simulateUserAction(key: String, actionId: String, replyText: String? = nil) {
        onAction?(key, actionId, replyText)
    }
}
