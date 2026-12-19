import XCTest
@testable import MacroidApp
import MacroidTransport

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

    func testKeychainServiceIdentifier() {
        XCTAssertEqual(KeychainTokenStore.serviceIdentifier, "dev.macroid.tokens")
    }
}
