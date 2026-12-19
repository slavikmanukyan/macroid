import XCTest
@testable import MacroidProtocol

final class TailscaleHostTests: XCTestCase {
    func testAcceptsCgnatRange() {
        XCTAssertTrue(TailscaleHost.isCgnatIPv4("100.64.0.10"))
        XCTAssertTrue(TailscaleHost.isCgnatIPv4("100.127.255.255"))
        XCTAssertTrue(TailscaleHost.isCgnatIPv4("100.64.0.0"))
    }

    func testRejectsLoosePrefixAndBadOctets() {
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("100.63.0.10"))
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("100.128.0.10"))
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("100.64.0.999"))
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("100.64.0"))
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("10.0.0.1"))
        XCTAssertFalse(TailscaleHost.isCgnatIPv4("100.64.00.10"))
    }

    func testIPv6ULAAndMagicDNS() {
        XCTAssertTrue(TailscaleHost.isTailscaleIPv6ULA("fd7a:115c:a1e0::1"))
        XCTAssertTrue(TailscaleHost.isMagicDNS("my-mac.tailnet.ts.net"))
        XCTAssertFalse(TailscaleHost.isMagicDNS("example.com"))
    }

    func testURLHostBracketsIPv6() {
        XCTAssertEqual(TailscaleHost.urlHost("fd7a:115c:a1e0::1"), "[fd7a:115c:a1e0::1]")
        XCTAssertEqual(TailscaleHost.urlHost("[fd7a:115c:a1e0::1]"), "[fd7a:115c:a1e0::1]")
        XCTAssertEqual(TailscaleHost.urlHost("my-mac.tailnet.ts.net"), "my-mac.tailnet.ts.net")
    }
}
