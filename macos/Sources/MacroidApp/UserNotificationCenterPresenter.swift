import AppKit
import Foundation
import MacroidProtocol
import UserNotifications

/// Production presenter. Failures are swallowed so an unsigned local build
/// still runs clipboard sync when banners cannot be posted.
final class UserNotificationCenterPresenter: NSObject, MirroredNotificationPresenting, FileDropNotificationPresenting, UNUserNotificationCenterDelegate, @unchecked Sendable {
    var onAction: (@Sendable (String, String, String?) -> Void)?
    var onDismiss: (@Sendable (String) -> Void)?
    var onAccept: (@Sendable (String?) -> Void)?
    var onDecline: (@Sendable (String?) -> Void)?

    private let center: UNUserNotificationCenter
    private let lock = NSLock()
    private var suppressedDismissals: Set<String> = []
    private var categories = ActiveNotificationCategorySet()
    private var presentedFileDropTransferId: String?
    private var fileDropAlertVisible = false

    init(center: UNUserNotificationCenter = .current()) {
        self.center = center
        super.init()
        center.delegate = self
    }

    func requestAuthorization() async {
        _ = try? await center.requestAuthorization(options: [.alert, .sound])
    }

    func present(_ notification: MirroredNotification) async {
        let categoryId = Self.categoryId(for: notification.key)
        let actions = notification.actions.prefix(MacroidConstants.maxNotificationActions).map { action in
            UNNotificationAction(
                identifier: action.id,
                title: action.title,
                options: []
            )
        }
        let category = UNNotificationCategory(
            identifier: categoryId,
            actions: Array(actions),
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
        let active = withLock { categories.upsert(category) }
        center.setNotificationCategories(Set(active))

        let content = UNMutableNotificationContent()
        content.title = notification.title.isEmpty ? notification.appName : notification.title
        content.subtitle = notification.appName
        content.body = notification.body
        content.sound = .default
        content.categoryIdentifier = categoryId
        content.userInfo = ["macroidKey": notification.key]
        content.threadIdentifier = notification.key

        let request = UNNotificationRequest(
            identifier: notification.key,
            content: content,
            trigger: nil
        )
        try? await center.add(request)
    }

    func dismiss(key: String) async {
        let active = withLock { () -> [UNNotificationCategory] in
            suppressedDismissals.insert(key)
            return categories.remove(identifier: Self.categoryId(for: key))
        }
        center.setNotificationCategories(Set(active))
        center.removeDeliveredNotifications(withIdentifiers: [key])
        center.removePendingNotificationRequests(withIdentifiers: [key])
    }

    func presentIncomingFileDrop(_ offer: IncomingFileDropNotification) async {
        let accept = UNNotificationAction(
            identifier: FileDropNotificationAction.accept,
            title: "Accept",
            options: [.foreground]
        )
        let decline = UNNotificationAction(
            identifier: FileDropNotificationAction.decline,
            title: "Decline",
            options: []
        )
        let category = UNNotificationCategory(
            identifier: FileDropNotificationAction.categoryId,
            actions: [accept, decline],
            intentIdentifiers: [],
            options: []
        )
        let active = withLock { categories.upsert(category) }
        center.setNotificationCategories(Set(active))

        let content = UNMutableNotificationContent()
        content.title = offer.title
        content.body = offer.body
        content.sound = .default
        content.categoryIdentifier = FileDropNotificationAction.categoryId
        content.userInfo = [
            "macroidFileDrop": true,
            FileDropNotificationAction.transferIdKey: offer.transferId
        ]
        content.threadIdentifier = FileDropNotificationAction.notificationId
        withLock { presentedFileDropTransferId = offer.transferId }

        let request = UNNotificationRequest(
            identifier: FileDropNotificationAction.notificationId,
            content: content,
            trigger: nil
        )
        try? await center.add(request)
        presentIncomingFileDropAlert(offer)
    }

    func presentTransferStatus(title: String, body: String) async {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let request = UNNotificationRequest(
            identifier: "macroid.filedrop.status.\(UUID().uuidString)",
            content: content,
            trigger: nil
        )
        try? await center.add(request)
    }

    func dismissIncomingFileDrop(matching transferId: String?) async {
        let shouldDismiss = withLock { () -> Bool in
            if let transferId, let current = presentedFileDropTransferId, current != transferId {
                return false
            }
            presentedFileDropTransferId = nil
            return true
        }
        guard shouldDismiss else { return }
        let active = withLock { categories.remove(identifier: FileDropNotificationAction.categoryId) }
        center.setNotificationCategories(Set(active))
        center.removeDeliveredNotifications(withIdentifiers: [FileDropNotificationAction.notificationId])
        center.removePendingNotificationRequests(withIdentifiers: [FileDropNotificationAction.notificationId])
        await MainActor.run {
            self.closeIncomingFileDropAlert()
        }
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification
    ) async -> UNNotificationPresentationOptions {
        [.banner, .sound, .list]
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse
    ) async {
        if response.notification.request.identifier == FileDropNotificationAction.notificationId
            || (response.notification.request.content.userInfo["macroidFileDrop"] as? Bool) == true {
            handleFileDropResponse(response)
            return
        }
        let key = (response.notification.request.content.userInfo["macroidKey"] as? String)
            ?? response.notification.request.identifier
        pruneCategory(for: key)
        if response.actionIdentifier == UNNotificationDismissActionIdentifier {
            if consumeSuppressed(key) { return }
            onDismiss?(key)
            return
        }
        if response.actionIdentifier == UNNotificationDefaultActionIdentifier {
            return
        }
        let reply = (response as? UNTextInputNotificationResponse)?.userText
        onAction?(key, response.actionIdentifier, reply)
    }

    private func handleFileDropResponse(_ response: UNNotificationResponse) {
        let transferId = response.notification.request.content.userInfo[FileDropNotificationAction.transferIdKey] as? String
        switch response.actionIdentifier {
        case FileDropNotificationAction.accept:
            onAccept?(transferId)
        case FileDropNotificationAction.decline:
            onDecline?(transferId)
        default:
            break
        }
    }

    /// Banner actions can be missed on a menu-bar app. Show the same Accept /
    /// Decline choice in a floating alert so an incoming file is never silent.
    private func presentIncomingFileDropAlert(_ offer: IncomingFileDropNotification) {
        Task { @MainActor in
            guard !self.fileDropAlertVisible else { return }
            self.fileDropAlertVisible = true
            NSApp.activate(ignoringOtherApps: true)
            let alert = NSAlert()
            alert.messageText = offer.title
            alert.informativeText = offer.body
            alert.alertStyle = .informational
            alert.addButton(withTitle: "Accept")
            alert.addButton(withTitle: "Decline")
            alert.window.level = .floating
            let response = alert.runModal()
            self.fileDropAlertVisible = false
            switch response {
            case .alertFirstButtonReturn:
                self.onAccept?(offer.transferId)
            case .alertSecondButtonReturn:
                self.onDecline?(offer.transferId)
            default:
                break
            }
        }
    }

    @MainActor
    private func closeIncomingFileDropAlert() {
        guard fileDropAlertVisible else { return }
        NSApp.stopModal()
        fileDropAlertVisible = false
    }

    private func pruneCategory(for key: String) {
        let active = withLock { categories.remove(identifier: Self.categoryId(for: key)) }
        center.setNotificationCategories(Set(active))
    }

    private func consumeSuppressed(_ key: String) -> Bool {
        withLock { suppressedDismissals.remove(key) != nil }
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }

    static func categoryId(for key: String) -> String {
        "macroid.notification.\(key)"
    }
}
