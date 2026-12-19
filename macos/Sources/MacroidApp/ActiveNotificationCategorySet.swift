import Foundation
import UserNotifications

/// Tracks the notification categories currently backing mirrored banners.
/// `UNUserNotificationCenter.setNotificationCategories` replaces the entire
/// registered set, so every present/dismiss must pass the full active list.
struct ActiveNotificationCategorySet {
    static let maxCount = 64

    private var order: [String] = []
    private var storage: [String: UNNotificationCategory] = [:]

    var identifiers: [String] { order }

    mutating func upsert(_ category: UNNotificationCategory) -> [UNNotificationCategory] {
        if storage[category.identifier] == nil {
            order.append(category.identifier)
        }
        storage[category.identifier] = category
        while order.count > Self.maxCount {
            let oldest = order.removeFirst()
            storage.removeValue(forKey: oldest)
        }
        return snapshot()
    }

    mutating func remove(identifier: String) -> [UNNotificationCategory] {
        storage.removeValue(forKey: identifier)
        order.removeAll { $0 == identifier }
        return snapshot()
    }

    func snapshot() -> [UNNotificationCategory] {
        order.compactMap { storage[$0] }
    }
}
