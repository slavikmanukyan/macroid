import UserNotifications
import XCTest
@testable import MacroidApp

final class ActiveNotificationCategorySetTests: XCTestCase {
    func testUpsertKeepsEarlierCategories() {
        var set = ActiveNotificationCategorySet()
        let first = category("macroid.notification.one")
        let second = category("macroid.notification.two")
        _ = set.upsert(first)
        let active = set.upsert(second)
        XCTAssertEqual(Set(active.map(\.identifier)), Set([first.identifier, second.identifier]))
        XCTAssertEqual(active.first?.options.contains(.customDismissAction), true)
        XCTAssertEqual(active.last?.actions.first?.identifier, "0")
    }

    func testRemoveDropsOnlyThatCategory() {
        var set = ActiveNotificationCategorySet()
        _ = set.upsert(category("macroid.notification.one"))
        _ = set.upsert(category("macroid.notification.two"))
        let remaining = set.remove(identifier: "macroid.notification.one")
        XCTAssertEqual(remaining.map(\.identifier), ["macroid.notification.two"])
    }

    func testUpsertPrunesOldestWhenOverCapacity() {
        var set = ActiveNotificationCategorySet()
        for index in 0..<(ActiveNotificationCategorySet.maxCount + 2) {
            _ = set.upsert(category("macroid.notification.\(index)"))
        }
        XCTAssertEqual(set.identifiers.count, ActiveNotificationCategorySet.maxCount)
        XCTAssertFalse(set.identifiers.contains("macroid.notification.0"))
        XCTAssertFalse(set.identifiers.contains("macroid.notification.1"))
        XCTAssertTrue(set.identifiers.contains("macroid.notification.2"))
    }

    private func category(_ identifier: String) -> UNNotificationCategory {
        UNNotificationCategory(
            identifier: identifier,
            actions: [UNNotificationAction(identifier: "0", title: "Reply", options: [])],
            intentIdentifiers: [],
            options: [.customDismissAction]
        )
    }
}
