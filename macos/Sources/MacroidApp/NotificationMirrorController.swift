import Foundation
import MacroidProtocol

/// Applies inbound Android notification frames and forwards Mac dismiss/action
/// events back to the phone. Presentation goes through [MirroredNotificationPresenting].
final class NotificationMirrorController: @unchecked Sendable {
    private let presenter: any MirroredNotificationPresenting
    private let lock = NSLock()
    private var knownKeys: Set<String> = []
    private var remotelyDismissed: Set<String> = []
    private var originByKey: [String: LowercaseUUID] = [:]

    var showBannersEnabled = true
    var peerSupportsMirrorEnabled = false
    var sendDismiss: (@Sendable (String, LowercaseUUID?) async -> Void)?
    var sendAction: (@Sendable (String, String, String?, LowercaseUUID?) async -> Void)?

    init(presenter: any MirroredNotificationPresenting) {
        self.presenter = presenter
        presenter.onDismiss = { [weak self] key in
            Task { await self?.handleLocalDismiss(key) }
        }
        presenter.onAction = { [weak self] key, actionId, reply in
            Task { await self?.handleLocalAction(key: key, actionId: actionId, replyText: reply) }
        }
    }

    func handlePost(_ post: NotificationPost, from peerId: LowercaseUUID?) async {
        guard peerSupportsMirrorEnabled, showBannersEnabled else { return }
        guard !post.key.isEmpty else { return }
        withLock {
            knownKeys.insert(post.key)
            remotelyDismissed.remove(post.key)
            if let peerId {
                originByKey[post.key] = peerId
            }
        }
        await presenter.present(
            MirroredNotification(
                key: post.key,
                appName: post.appName,
                title: post.title,
                body: post.text,
                actions: post.actions
            )
        )
    }

    func handleRemoteDismiss(_ dismiss: NotificationDismiss) async {
        guard !dismiss.key.isEmpty else { return }
        withLock {
            remotelyDismissed.insert(dismiss.key)
            knownKeys.remove(dismiss.key)
            originByKey.removeValue(forKey: dismiss.key)
        }
        await presenter.dismiss(key: dismiss.key)
    }

    func handleLocalDismiss(_ key: String) async {
        let (suppressed, origin) = withLock { () -> (Bool, LowercaseUUID?) in
            let suppressed = remotelyDismissed.remove(key) != nil
            let origin = originByKey.removeValue(forKey: key)
            knownKeys.remove(key)
            return (suppressed, origin)
        }
        if suppressed { return }
        guard peerSupportsMirrorEnabled else { return }
        await sendDismiss?(key, origin)
    }

    func handleLocalAction(key: String, actionId: String, replyText: String?) async {
        guard peerSupportsMirrorEnabled else { return }
        guard !key.isEmpty, !actionId.isEmpty else { return }
        let origin = withLock { originByKey[key] }
        await sendAction?(key, actionId, replyText, origin)
    }

    func origin(for key: String) -> LowercaseUUID? {
        withLock { originByKey[key] }
    }

    private func withLock<T>(_ body: () -> T) -> T {
        lock.lock()
        defer { lock.unlock() }
        return body()
    }
}
