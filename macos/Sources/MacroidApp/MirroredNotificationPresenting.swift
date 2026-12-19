import Foundation
import MacroidProtocol

/// A mirrored Android notification ready to show as a macOS banner.
struct MirroredNotification: Equatable, Sendable {
    var key: String
    var appName: String
    var title: String
    var body: String
    var actions: [NotificationAction]
}

/// Testable seam over `UNUserNotificationCenter` so unit tests do not need
/// bundle notification entitlements.
protocol MirroredNotificationPresenting: AnyObject, Sendable {
    var onAction: (@Sendable (String, String, String?) -> Void)? { get set }
    var onDismiss: (@Sendable (String) -> Void)? { get set }

    func requestAuthorization() async
    func present(_ notification: MirroredNotification) async
    func dismiss(key: String) async
}
