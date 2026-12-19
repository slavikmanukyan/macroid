import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class EndpointTests: XCTestCase {
    func testGenericMagicDNSURLs() {
        let endpoint = PeerEndpoint(host: "my-mac.tailnet.ts.net")
        XCTAssertEqual(endpoint.httpBase?.absoluteString, "http://my-mac.tailnet.ts.net:17490")
        XCTAssertEqual(endpoint.wsURL?.absoluteString, "ws://my-mac.tailnet.ts.net:17490/v1/ws")
    }

    func testBearerHeader() {
        let token = DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA")
        XCTAssertEqual(
            MacroidAuth.bearerHeader(token: token),
            "Bearer macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        )
    }
}
