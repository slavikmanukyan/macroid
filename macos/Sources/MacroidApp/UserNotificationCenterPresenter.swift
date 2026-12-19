import Foundation
import MacroidProtocol
import UserNotifications

/// Production presenter. Failures are swallowed so an unsigned local build
/// still runs clipboard sync when banners cannot be posted.
final class UserNotificationCenterPresenter: NSObject, MirroredNotificationPresenting, UNUserNotificationCenterDelegate, @unchecked Sendable {
    var onAction: (@Sendable (String, String, String?) -> Void)?
    var onDismiss: (@Sendable (String) -> Void)?

    private let center: UNUserNotificationCenter
    private let lock = NSLock()
    private var suppressedDismissals: Set<String> = []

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
        center.setNotificationCategories([category])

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
        lock.lock()
        suppressedDismissals.insert(key)
        lock.unlock()
        center.removeDeliveredNotifications(withIdentifiers: [key])
        center.removePendingNotificationRequests(withIdentifiers: [key])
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
        let key = (response.notification.request.content.userInfo["macroidKey"] as? String)
            ?? response.notification.request.identifier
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

    private func consumeSuppressed(_ key: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        return suppressedDismissals.remove(key) != nil
    }

    static func categoryId(for key: String) -> String {
        "macroid.notification.\(key)"
    }
}
