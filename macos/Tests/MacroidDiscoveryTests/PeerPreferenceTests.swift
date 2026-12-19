import XCTest
@testable import MacroidDiscovery

final class PeerPreferenceTests: XCTestCase {
    func testPrefersMagicDNS() {
        let peer = TailscalePeer(
            id: "n1",
            hostname: "my-mac",
            dnsName: "my-mac.tailnet.ts.net",
            tailscaleIPs: ["100.64.0.10"],
            online: true,
            os: "macOS"
        )
        XCTAssertEqual(peer.preferredHost, "my-mac.tailnet.ts.net")
    }

    func testFallsBackToStrictCgnatNotLoosePrefix() {
        let peer = TailscalePeer(
            id: "n2",
            hostname: "my-mac",
            dnsName: "my-mac.local",
            tailscaleIPs: ["100.63.0.10", "100.64.0.999", "100.64.0.10"],
            online: true,
            os: "macOS"
        )
        XCTAssertEqual(peer.preferredHost, "100.64.0.10")
    }

    func testFallsBackToIPv6ULAInsteadOfHostname() {
        let peer = TailscalePeer(
            id: "n3",
            hostname: "my-mac",
            dnsName: "my-mac.local",
            tailscaleIPs: ["100.63.0.10", "fd7a:115c:a1e0::10"],
            online: true,
            os: "macOS"
        )
        XCTAssertEqual(peer.preferredHost, "fd7a:115c:a1e0::10")
    }
}
