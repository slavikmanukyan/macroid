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
}
