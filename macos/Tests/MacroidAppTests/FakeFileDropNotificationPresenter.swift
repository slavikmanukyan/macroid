import Foundation
@testable import MacroidApp

final class FakeFileDropNotificationPresenter: FileDropNotificationPresenting, @unchecked Sendable {
    var onAccept: (@Sendable (String?) -> Void)?
    var onDecline: (@Sendable (String?) -> Void)?
    var presented: [IncomingFileDropNotification] = []
    var dismissedTransferIds: [String?] = []
    var authorizationRequested = false
    var authorizationGate: (@Sendable () async -> Void)?
    private(set) var currentTransferId: String?

    var dismissCount: Int { dismissedTransferIds.count }

    func requestAuthorization() async {
        authorizationRequested = true
        await authorizationGate?()
    }

    func presentIncomingFileDrop(_ offer: IncomingFileDropNotification) async {
        presented.append(offer)
        currentTransferId = offer.transferId
    }

    func dismissIncomingFileDrop(matching transferId: String?) async {
        if let transferId, let currentTransferId, currentTransferId != transferId {
            return
        }
        dismissedTransferIds.append(transferId)
        currentTransferId = nil
    }

    func simulateAccept(transferId: String? = nil) {
        onAccept?(transferId ?? presented.last?.transferId)
    }

    func simulateDecline(transferId: String? = nil) {
        onDecline?(transferId ?? presented.last?.transferId)
    }
}
