import XCTest
import MacroidProtocol
@testable import MacroidTransport

final class BindAndConfigTests: XCTestCase {
    func testProductionRejectsWildcardAndLoopback() {
        XCTAssertThrowsError(
            try TransportConfiguration.production(
                bindAddress: "0.0.0.0",
                advertisedHost: "my-mac.tailnet.ts.net"
            )
        )
        XCTAssertThrowsError(
            try TransportConfiguration.production(
                bindAddress: "127.0.0.1",
                advertisedHost: "my-mac.tailnet.ts.net"
            )
        )
        XCTAssertThrowsError(
            try TransportConfiguration.production(
                bindAddress: "192.168.1.10",
                advertisedHost: "my-mac.tailnet.ts.net"
            )
        )
    }

    func testProductionAcceptsCgnatAndULA() throws {
        let cgnat = try TransportConfiguration.production(
            bindAddress: "100.64.0.10",
            advertisedHost: "my-mac.tailnet.ts.net"
        )
        XCTAssertFalse(cgnat.allowLoopback)
        XCTAssertEqual(cgnat.maxFrameBytes, 2_621_440)

        let ula = try TransportConfiguration.production(
            bindAddress: "fd7a:115c:a1e0::1",
            advertisedHost: "my-mac.tailnet.ts.net"
        )
        XCTAssertEqual(ula.bindAddress, "fd7a:115c:a1e0::1")
    }

    func testLoopbackRequiresExplicitTestOption() {
        XCTAssertFalse(TransportBindPolicy.isAllowedBindAddress("127.0.0.1", allowLoopback: false))
        let configuration = TransportConfiguration.loopbackForTesting()
        XCTAssertTrue(configuration.allowLoopback)
        XCTAssertEqual(configuration.bindAddress, "127.0.0.1")
        XCTAssertNoThrow(try configuration.validate())
    }

    func testSourceAddressNormalization() {
        XCTAssertTrue(SourceAddress.isAllowed("127.0.0.1", allowLoopback: true))
        XCTAssertFalse(SourceAddress.isAllowed("127.0.0.1", allowLoopback: false))
        XCTAssertTrue(SourceAddress.isAllowed("::ffff:100.64.0.10", allowLoopback: false))
        XCTAssertFalse(SourceAddress.isAllowed("8.8.8.8", allowLoopback: true))
        XCTAssertFalse(SourceAddress.isAllowed("0.0.0.0", allowLoopback: true))
    }
}
