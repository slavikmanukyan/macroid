import Foundation
import MacroidProtocol
import Security

/// A successfully paired peer. `token` is a secret; never log this value.
public struct PairedDevice: Sendable, Equatable, Codable {
    public var deviceId: LowercaseUUID
    public var deviceName: String
    public var platform: Platform
    public var appVersion: String
    public var token: String
    public var pairedAt: Date

    public init(
        deviceId: LowercaseUUID,
        deviceName: String,
        platform: Platform,
        appVersion: String,
        token: String,
        pairedAt: Date
    ) {
        self.deviceId = deviceId
        self.deviceName = deviceName
        self.platform = platform
        self.appVersion = appVersion
        self.token = token
        self.pairedAt = pairedAt
    }
}

/// Persistence seam for issued device tokens. Production uses Keychain.
public protocol TokenStore: Sendable {
    func save(_ device: PairedDevice) async throws
    func device(id: LowercaseUUID) async throws -> PairedDevice?
    func device(token: DeviceToken) async throws -> PairedDevice?
    func revoke(token: DeviceToken) async throws
    func revoke(deviceId: LowercaseUUID) async throws
    func allDevices() async throws -> [PairedDevice]
}

public enum TokenStoreError: Error, Equatable, Sendable {
    case keychain(OSStatus)
    case encodingFailed
}

/// In-memory store for tests and ephemeral hosts.
public actor InMemoryTokenStore: TokenStore {
    private var byDevice: [LowercaseUUID: PairedDevice] = [:]

    public init() {}

    public func save(_ device: PairedDevice) async throws {
        byDevice[device.deviceId] = device
    }

    public func device(id: LowercaseUUID) async throws -> PairedDevice? {
        byDevice[id]
    }

    public func device(token: DeviceToken) async throws -> PairedDevice? {
        for device in byDevice.values {
            if ConstantTime.equals(device.token, token.raw) {
                return device
            }
        }
        return nil
    }

    public func revoke(token: DeviceToken) async throws {
        if let match = try await device(token: token) {
            byDevice.removeValue(forKey: match.deviceId)
        }
    }

    public func revoke(deviceId: LowercaseUUID) async throws {
        byDevice.removeValue(forKey: deviceId)
    }

    public func allDevices() async throws -> [PairedDevice] {
        Array(byDevice.values)
    }
}

/// macOS Keychain-backed token store. Tokens never leave this device.
public actor KeychainTokenStore: TokenStore {
    private let service: String
    private let encoder = MacroidJSON.encoder()
    private let decoder = MacroidJSON.decoder()

    public init(service: String = "dev.macroid.tokens") {
        self.service = service
    }

    public func save(_ device: PairedDevice) async throws {
        try deleteAccount(device.deviceId.description)
        let data: Data
        do {
            data = try encoder.encode(device)
        } catch {
            throw TokenStoreError.encodingFailed
        }
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: device.deviceId.description,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly,
            kSecValueData as String: data
        ]
        let status = SecItemAdd(query as CFDictionary, nil)
        guard status == errSecSuccess else {
            throw TokenStoreError.keychain(status)
        }
    }

    public func device(id: LowercaseUUID) async throws -> PairedDevice? {
        try loadAccount(id.description)
    }

    public func device(token: DeviceToken) async throws -> PairedDevice? {
        for device in try await allDevices() {
            if ConstantTime.equals(device.token, token.raw) {
                return device
            }
        }
        return nil
    }

    public func revoke(token: DeviceToken) async throws {
        if let match = try await device(token: token) {
            try deleteAccount(match.deviceId.description)
        }
    }

    public func revoke(deviceId: LowercaseUUID) async throws {
        try deleteAccount(deviceId.description)
    }

    public func allDevices() async throws -> [PairedDevice] {
        // macOS returns errSecParam (-50) when kSecMatchLimitAll is combined
        // with kSecReturnData. List accounts first, then load each secret.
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
            throw TokenStoreError.keychain(status)
        }
        var devices: [PairedDevice] = []
        for row in Self.attributeRows(from: item) {
            guard let account = row[kSecAttrAccount as String] as? String else { continue }
            if let device = try loadAccount(account) {
                devices.append(device)
            }
        }
        return devices
    }

    /// `kSecMatchLimitAll` returns an array for many items and may return a
    /// single dictionary when only one item matches.
    private static func attributeRows(from item: CFTypeRef?) -> [[String: Any]] {
        if let rows = item as? [[String: Any]] {
            return rows
        }
        if let row = item as? [String: Any] {
            return [row]
        }
        return []
    }

    private func loadAccount(_ account: String) throws -> PairedDevice? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        let status = SecItemCopyMatching(query as CFDictionary, &item)
        if status == errSecItemNotFound {
            return nil
        }
        guard status == errSecSuccess, let data = item as? Data else {
            throw TokenStoreError.keychain(status)
        }
        return try decoder.decode(PairedDevice.self, from: data)
    }

    private func deleteAccount(_ account: String) throws {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: account
        ]
        let status = SecItemDelete(query as CFDictionary)
        if status != errSecSuccess && status != errSecItemNotFound {
            throw TokenStoreError.keychain(status)
        }
    }
}
