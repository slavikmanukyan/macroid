import Foundation
import MacroidTransport
import Security

enum TokenStoreError: Error, Equatable, Sendable {
    case unexpectedStatus(OSStatus)
    case invalidData
}

/// Persistence seam for device tokens. Production uses the macOS Keychain.
protocol TokenStoring: Sendable {
    func save(token: DeviceToken, for deviceId: String) throws
    func token(for deviceId: String) throws -> DeviceToken?
    func delete(deviceId: String) throws
    func allDeviceIds() throws -> [String]
}

/// Keychain-backed token store scoped to `dev.macroid.tokens`.
/// Tokens never go to UserDefaults, logs, or source control.
final class KeychainTokenStore: TokenStoring, @unchecked Sendable {
    static let serviceIdentifier = "dev.macroid.tokens"

    private let service: String
    private let lock = NSLock()

    init(service: String = KeychainTokenStore.serviceIdentifier) {
        self.service = service
    }

    func save(token: DeviceToken, for deviceId: String) throws {
        lock.lock()
        defer { lock.unlock() }
        try deleteUnlocked(deviceId: deviceId)
        let payload = Data(token.raw.utf8)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceId,
            kSecValueData as String: payload,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecAttrSynchronizable as String: kCFBooleanFalse as Any
        ]
        let status = SecItemAdd(query as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw TokenStoreError.unexpectedStatus(status)
        }
    }

    func token(for deviceId: String) throws -> DeviceToken? {
        lock.lock()
        defer { lock.unlock() }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceId,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess else {
            throw TokenStoreError.unexpectedStatus(status)
        }
        guard let data = item as? Data, let raw = String(data: data, encoding: .utf8) else {
            throw TokenStoreError.invalidData
        }
        return DeviceToken(raw)
    }

    func delete(deviceId: String) throws {
        lock.lock()
        defer { lock.unlock() }
        try deleteUnlocked(deviceId: deviceId)
    }

    func allDeviceIds() throws -> [String] {
        lock.lock()
        defer { lock.unlock() }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecReturnAttributes as String: true,
            kSecMatchLimit as String: kSecMatchLimitAll
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            return []
        }
        guard status == errSecSuccess else {
            throw TokenStoreError.unexpectedStatus(status)
        }
        if let rows = item as? [[String: Any]] {
            return rows.compactMap { $0[kSecAttrAccount as String] as? String }.sorted()
        }
        if let row = item as? [String: Any], let account = row[kSecAttrAccount as String] as? String {
            return [account]
        }
        return []
    }

    private func deleteUnlocked(deviceId: String) throws {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: deviceId
        ]
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else {
            throw TokenStoreError.unexpectedStatus(status)
        }
    }
}
