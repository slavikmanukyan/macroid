import Foundation
@testable import MacroidApp

final class FakeFileDropNotificationPresenter: FileDropNotificationPresenting, @unchecked Sendable {
    var onAccept: (@Sendable () -> Void)?
    var onDecline: (@Sendable () -> Void)?
    var presented: [IncomingFileDropNotification] = []
    var dismissCount = 0
    var authorizationRequested = false

    func requestAuthorization() async {
        authorizationRequested = true
    }

    func presentIncomingFileDrop(_ offer: IncomingFileDropNotification) async {
        presented.append(offer)
    }

    func dismissIncomingFileDrop() async {
        dismissCount += 1
    }

    func simulateAccept() {
        onAccept?()
    }

    func simulateDecline() {
        onDecline?()
    }
}
