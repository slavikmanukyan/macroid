import Foundation
import MacroidProtocol
import Security
import XCTest
@testable import MacroidTransport

final class KeychainTokenStoreTests: XCTestCase {
    private var service: String!
    private var store: KeychainTokenStore!

    override func setUp() {
        super.setUp()
        service = "dev.macroid.tokens.test.\(UUID().uuidString.lowercased())"
        store = KeychainTokenStore(service: service)
    }

    override func tearDown() {
        if let service {
            let query: [String: Any] = [
                kSecClass as String: kSecClassGenericPassword,
                kSecAttrService as String: service
            ]
            SecItemDelete(query as CFDictionary)
        }
        store = nil
        service = nil
        super.tearDown()
    }

    func testAllDevicesAndTokenLookupReadSavedKeychainItems() async throws {
        let phone = PairedDevice(
            deviceId: TestSupport.phoneId,
            deviceName: "My Phone",
            platform: .android,
            appVersion: "0.1.0",
            token: "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA",
            pairedAt: Date(timeIntervalSince1970: 1_700_000_000)
        )
        try await store.save(phone)

        let listed = try await store.allDevices()
        XCTAssertEqual(listed.map(\.deviceId), [phone.deviceId])
        XCTAssertEqual(listed.first?.deviceName, "My Phone")

        let byToken = try await store.device(token: DeviceToken(phone.token))
        XCTAssertEqual(byToken?.deviceId, phone.deviceId)
        XCTAssertEqual(byToken?.token, phone.token)

        let secondId = LowercaseUUID(string: "cccccccc-cccc-4ccc-8ccc-cccccccccccc")!
        let tablet = PairedDevice(
            deviceId: secondId,
            deviceName: "My Tablet",
            platform: .android,
            appVersion: "0.1.0",
            token: "macroid_c2Vjb25kLXRlc3QtdG9rZW4tbm90LWEtc2VjcmV0",
            pairedAt: Date(timeIntervalSince1970: 1_700_000_100)
        )
        try await store.save(tablet)

        let both = try await store.allDevices()
        XCTAssertEqual(Set(both.map(\.deviceId)), Set([phone.deviceId, tablet.deviceId]))
        let tabletMatch = try await store.device(token: DeviceToken(tablet.token))
        XCTAssertEqual(tabletMatch?.deviceId, secondId)
    }
}
