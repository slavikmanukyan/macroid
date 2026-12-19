import XCTest
@testable import MacroidProtocol

final class NotificationMessageTests: XCTestCase {
    func testNotificationTypesRoundTrip() throws {
        XCTAssertEqual(MessageType(rawValue: "notification.post"), .notificationPost)
        XCTAssertEqual(MessageType(rawValue: "notification.dismiss"), .notificationDismiss)
        XCTAssertEqual(MessageType(rawValue: "notification.action"), .notificationAction)
        XCTAssertEqual(MessageRouter.namespace(of: "notification.post"), "notification")
    }

    func testPostDismissAndActionEncode() throws {
        let post = NotificationPost(
            key: "0|com.example.chat|1|null|10001",
            packageName: "com.example.chat",
            appName: "Example Chat",
            title: "New message",
            text: MacroidConstants.redactedNotificationText,
            redacted: true,
            actions: [NotificationAction(id: "0", title: "Reply")]
        )
        let decodedPost = try MacroidJSON.decode(NotificationPost.self, from: try MacroidJSON.encode(post))
        XCTAssertEqual(decodedPost, post)

        let dismiss = NotificationDismiss(key: post.key)
        let decodedDismiss = try MacroidJSON.decode(NotificationDismiss.self, from: try MacroidJSON.encode(dismiss))
        XCTAssertEqual(decodedDismiss, dismiss)

        let action = NotificationActionInvoke(key: post.key, actionId: "0", replyText: "On my way")
        let decodedAction = try MacroidJSON.decode(
            NotificationActionInvoke.self,
            from: try MacroidJSON.encode(action)
        )
        XCTAssertEqual(decodedAction, action)
    }

    func testHelloAdvertisesNotificationMirror() {
        XCTAssertTrue(DeviceHello.v1Capabilities.contains("notification.mirror"))
    }
}
