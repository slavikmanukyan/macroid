import Foundation

/// Used when tests construct `AppModel` without a notification center.
final class NoOpMirroredNotificationPresenter: MirroredNotificationPresenting, @unchecked Sendable {
    var onAction: (@Sendable (String, String, String?) -> Void)?
    var onDismiss: (@Sendable (String) -> Void)?

    func requestAuthorization() async {}
    func present(_ notification: MirroredNotification) async {}
    func dismiss(key: String) async {}
}
