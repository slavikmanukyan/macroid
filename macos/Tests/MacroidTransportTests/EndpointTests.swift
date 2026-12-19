import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class EndpointTests: XCTestCase {
    func testGenericMagicDNSURLs() {
        let endpoint = PeerEndpoint(host: "my-mac.tailnet.ts.net")
        XCTAssertEqual(endpoint.httpBase?.absoluteString, "http://my-mac.tailnet.ts.net:17490")
        XCTAssertEqual(endpoint.wsURL?.absoluteString, "ws://my-mac.tailnet.ts.net:17490/v1/ws")
        XCTAssertEqual(endpoint.wssURL?.absoluteString, "wss://my-mac.tailnet.ts.net:17490/v1/ws")
    }

    func testIPv6ULAURLsAreBracketed() {
        let endpoint = PeerEndpoint(host: "fd7a:115c:a1e0::1")
        XCTAssertEqual(endpoint.httpBase?.absoluteString, "http://[fd7a:115c:a1e0::1]:17490")
        XCTAssertEqual(endpoint.wsURL?.absoluteString, "ws://[fd7a:115c:a1e0::1]:17490/v1/ws")
        XCTAssertEqual(endpoint.wssURL?.absoluteString, "wss://[fd7a:115c:a1e0::1]:17490/v1/ws")
    }

    func testAlreadyBracketedIPv6IsNotDoubleWrapped() {
        let endpoint = PeerEndpoint(host: "[fd7a:115c:a1e0::1]")
        XCTAssertEqual(endpoint.wsURL?.absoluteString, "ws://[fd7a:115c:a1e0::1]:17490/v1/ws")
    }

    func testBearerHeader() {
        let token = DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA")
        XCTAssertEqual(
            MacroidAuth.bearerHeader(token: token),
            "Bearer macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        )
    }

    func testDeviceTokenRedactsRawSecret() {
        let raw = "macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"
        let token = DeviceToken(raw)
        XCTAssertEqual(String(describing: token), "DeviceToken(***)")
        XCTAssertEqual(String(reflecting: token), "DeviceToken(***)")
        XCTAssertFalse(String(describing: token).contains(raw))
        XCTAssertFalse(String(reflecting: token).contains("macroid_"))
        XCTAssertFalse("\(token)".contains(raw))
    }

    func testBindPolicyUsesStrictCgnat() {
        XCTAssertTrue(TransportBindPolicy.isAllowedBindAddress("100.64.0.10", allowLoopback: false))
        XCTAssertFalse(TransportBindPolicy.isAllowedBindAddress("100.63.0.10", allowLoopback: false))
        XCTAssertFalse(TransportBindPolicy.isAllowedBindAddress("100.64.0.999", allowLoopback: false))
        XCTAssertTrue(TransportBindPolicy.isAllowedBindAddress("127.0.0.1", allowLoopback: true))
        XCTAssertFalse(TransportBindPolicy.isAllowedBindAddress("127.0.0.1", allowLoopback: false))
    }
}
