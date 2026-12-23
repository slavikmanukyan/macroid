import Security
import XCTest
@testable import MacroidApp
import MacroidTransport
import MacroidProtocol

final class TokenStoreTests: XCTestCase {
    func testInMemoryRoundTripAndDelete() throws {
        let store = InMemoryTokenStore()
        let token = DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA")
        try store.save(token: token, for: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
        XCTAssertEqual(try store.token(for: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")?.raw, token.raw)
        XCTAssertEqual(try store.allDeviceIds(), ["bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"])
        try store.delete(deviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
        XCTAssertNil(try store.token(for: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"))
        XCTAssertTrue(try store.allDeviceIds().isEmpty)
    }

    func testHostKeychainStoreUsesSharedServiceName() {
        // Production tokens are JSON PairedDevice records in this Keychain service.
        _ = MacroidTransport.KeychainTokenStore(service: "dev.macroid.tokens")
    }

    func testHostKeychainStoreFindsSavedDeviceByToken() async throws {
        let service = "dev.macroid.tokens.test.app.\(UUID().uuidString.lowercased())"
        let store = MacroidTransport.KeychainTokenStore(service: service)
        defer {
            let query: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: service
            ]
            SecItemDelete(query as CFDictionary)
        }
        let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
        let token = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        try await store.save(
            PairedDevice(
                deviceId: phoneId,
                deviceName: "My Phone",
                platform: .android,
                appVersion: "0.1.0",
                token: token,
                pairedAt: Date()
            )
        )
        let listed = try await store.allDevices()
        XCTAssertEqual(listed.map(\.deviceId), [phoneId])
        let matched = try await store.device(token: DeviceToken(token))
        XCTAssertEqual(matched?.deviceId, phoneId)
    }
}
