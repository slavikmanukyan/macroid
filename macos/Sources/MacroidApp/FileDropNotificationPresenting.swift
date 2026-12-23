import Foundation

/// Incoming file-drop banner payload. Kept free of UserNotifications so tests stay headless.
struct IncomingFileDropNotification: Equatable, Sendable {
    var transferId: String
    var filename: String
    var byteLength: Int
    var senderName: String

    var title: String { "Incoming file" }

    var body: String {
        "\(filename) · \(TransferFormatting.incomingOfferCaption(byteLength: byteLength, senderName: senderName))"
    }
}

/// Testable seam over local file-drop banners. Production uses `UNUserNotificationCenter`.
protocol FileDropNotificationPresenting: AnyObject, Sendable {
    var onAccept: (@Sendable (String?) -> Void)? { get set }
    var onDecline: (@Sendable (String?) -> Void)? { get set }

    func requestAuthorization() async
    func presentIncomingFileDrop(_ offer: IncomingFileDropNotification) async
    func dismissIncomingFileDrop(matching transferId: String?) async
    func presentTransferStatus(title: String, body: String) async
}

extension FileDropNotificationPresenting {
    func dismissIncomingFileDrop() async {
        await dismissIncomingFileDrop(matching: nil)
    }

    func presentTransferStatus(title: String, body: String) async {}
}

enum FileDropNotificationAction {
    static let notificationId = "macroid.filedrop.incoming"
    static let categoryId = "macroid.filedrop.incoming"
    static let accept = "macroid.filedrop.accept"
    static let decline = "macroid.filedrop.decline"
    static let transferIdKey = "macroidFileDropTransferId"
}
