import XCTest
@testable import MacroidDiscovery

final class TailscaleAddressTests: XCTestCase {
    func testTrimsTrailingDotFromMagicDNS() {
        XCTAssertEqual(
            TailscaleAddresses.normalizedDNSName("my-mac.tailnet.ts.net."),
            "my-mac.tailnet.ts.net"
        )
        XCTAssertEqual(
            TailscaleAddresses.normalizedDNSName("my-phone.tailnet.ts.net."),
            "my-phone.tailnet.ts.net"
        )
        XCTAssertTrue(TailscaleAddresses.isMagicDNS("my-mac.tailnet.ts.net."))
        XCTAssertTrue(TailscaleAddresses.isMagicDNS("my-phone.tailnet.ts.net"))
    }

    func testAcceptsValidTailscaleIPv6ULA() {
        XCTAssertTrue(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::1"))
        XCTAssertTrue(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::10"))
        XCTAssertTrue(TailscaleAddresses.isTailscaleIPv6ULA("FD7A:115C:A1E0:0:0:0:0:1"))
        XCTAssertTrue(TailscaleAddresses.isTailscaleIPv6ULA("[fd7a:115c:a1e0::10]"))
        XCTAssertTrue(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0:ab12:cd34:0:0:1"))
    }

    func testRejectsMalformedIPv6EvenWithULAPrefix() {
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0:"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0:not-valid"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::gggg"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::1::2"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0:::1"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::1%eth0"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e0::1/48"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("fd7a:115c:a1e1::1"))
        XCTAssertFalse(TailscaleAddresses.isTailscaleIPv6ULA("::1"))
    }

    func testStrictCgnatRange() {
        XCTAssertTrue(TailscaleAddresses.isCgnatIPv4("100.64.0.10"))
        XCTAssertTrue(TailscaleAddresses.isCgnatIPv4("100.127.255.255"))
        XCTAssertTrue(TailscaleAddresses.isCgnatIPv4("100.64.0.0"))
        XCTAssertFalse(TailscaleAddresses.isCgnatIPv4("100.63.0.10"))
        XCTAssertFalse(TailscaleAddresses.isCgnatIPv4("100.128.0.10"))
        XCTAssertFalse(TailscaleAddresses.isCgnatIPv4("100.64.0.999"))
        XCTAssertFalse(TailscaleAddresses.isCgnatIPv4("100.64.00.10"))
    }

    func testSanitizedIPsDropInvalidCgnatAndKeepULA() {
        let sanitized = TailscaleAddresses.sanitizedTailscaleIPs([
            "100.63.0.10",
            "100.128.0.10",
            "100.64.0.999",
            "100.64.0.10",
            "fd7a:115c:a1e0::10",
            "fd7a:115c:a1e0:not-valid"
        ])
        XCTAssertEqual(sanitized, ["100.64.0.10", "fd7a:115c:a1e0::10"])
    }
}
