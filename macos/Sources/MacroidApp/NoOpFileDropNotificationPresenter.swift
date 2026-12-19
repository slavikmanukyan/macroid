import Foundation

/// Used when tests construct `AppModel` without a notification center.
final class NoOpFileDropNotificationPresenter: FileDropNotificationPresenting, @unchecked Sendable {
    var onAccept: (@Sendable (String?) -> Void)?
    var onDecline: (@Sendable (String?) -> Void)?

    func requestAuthorization() async {}
    func presentIncomingFileDrop(_ offer: IncomingFileDropNotification) async {}
    func dismissIncomingFileDrop(matching transferId: String?) async {}
}
