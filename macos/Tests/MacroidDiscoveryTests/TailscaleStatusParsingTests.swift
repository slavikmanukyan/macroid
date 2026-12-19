import XCTest
@testable import MacroidDiscovery

final class TailscaleStatusParsingTests: XCTestCase {
    func testParsesSelfAddressesAndTrimsMagicDNS() throws {
        let snapshot = try TailscaleStatusParser.parse(Data(DiscoveryFixtures.runningStatusJSON.utf8))
        XCTAssertEqual(snapshot.selfNode.hostname, "my-mac")
        XCTAssertEqual(snapshot.selfNode.dnsName, "my-mac.tailnet.ts.net")
        XCTAssertEqual(snapshot.selfNode.magicDNSName, "my-mac.tailnet.ts.net")
        XCTAssertEqual(snapshot.selfNode.cgnatIPv4, "100.64.0.10")
        XCTAssertEqual(snapshot.selfNode.ipv6ULA, "fd7a:115c:a1e0::10")
        XCTAssertEqual(snapshot.selfNode.preferredPairingHost, "my-mac.tailnet.ts.net")
        XCTAssertEqual(snapshot.selfNode.bindAddress, "100.64.0.10")
        XCTAssertFalse(snapshot.selfNode.dnsName.hasSuffix("."))
    }

    func testParsesPeersAndPrefersMagicDNS() throws {
        let snapshot = try TailscaleStatusParser.parse(Data(DiscoveryFixtures.runningStatusJSON.utf8))
        let phone = try XCTUnwrap(snapshot.peers.first(where: { $0.id == "n-phone" }))
        XCTAssertEqual(phone.hostname, "my-phone")
        XCTAssertEqual(phone.dnsName, "my-phone.tailnet.ts.net")
        XCTAssertEqual(phone.os, "android")
        XCTAssertTrue(phone.online)
        XCTAssertEqual(phone.preferredHost, "my-phone.tailnet.ts.net")
        XCTAssertEqual(phone.cgnatIPv4, "100.127.255.255")
        XCTAssertEqual(phone.ipv6ULA, "fd7a:115c:a1e0::11")
        XCTAssertTrue(phone.isAndroid)
    }

    func testDropsInvalidPeerAddresses() throws {
        let snapshot = try TailscaleStatusParser.parse(Data(DiscoveryFixtures.runningStatusJSON.utf8))
        let linux = try XCTUnwrap(snapshot.peers.first(where: { $0.id == "n-linux" }))
        XCTAssertEqual(linux.tailscaleIPs, ["100.64.0.0"])
        XCTAssertEqual(linux.preferredHost, "100.64.0.0")
    }

    func testOfflinePeerFiltering() async throws {
        let discovery = TailscaleStatusDiscovery(
            jsonProvider: StaticTailscaleStatusJSONProvider(utf8: DiscoveryFixtures.runningStatusJSON)
        )
        let online = try await discovery.peers()
        XCTAssertEqual(Set(online.map(\.id)), Set(["n-phone", "n-linux"]))
        XCTAssertFalse(online.contains(where: { $0.id == "n-offline" }))

        let android = try await discovery.androidPeers()
        XCTAssertEqual(android.map(\.id), ["n-phone"])

        let all = TailscaleStatusDiscovery(
            jsonProvider: StaticTailscaleStatusJSONProvider(utf8: DiscoveryFixtures.runningStatusJSON),
            includeOfflinePeers: true
        )
        let everyone = try await all.peers()
        XCTAssertEqual(Set(everyone.map(\.id)), Set(["n-phone", "n-offline", "n-linux"]))
    }

    func testStoppedBackendIsNotRunning() {
        XCTAssertThrowsError(
            try TailscaleStatusParser.parse(Data(DiscoveryFixtures.stoppedStatusJSON.utf8))
        ) { error in
            XCTAssertEqual(error as? DiscoveryError, .tailscaleNotRunning)
        }
    }

    func testInvalidJSONFailsDecode() {
        XCTAssertThrowsError(
            try TailscaleStatusParser.parse(Data(DiscoveryFixtures.invalidJSON.utf8))
        ) { error in
            XCTAssertEqual(error as? DiscoveryError, .jsonDecodeFailed)
        }
    }

    func testFallsBackToPeerDictionaryKeyWhenIDMissing() throws {
        let snapshot = try TailscaleStatusParser.parse(Data(DiscoveryFixtures.peerMissingIDJSON.utf8))
        XCTAssertEqual(snapshot.peers.map(\.id), ["nodekey:missing-id"])
        XCTAssertEqual(snapshot.peers.first?.dnsName, "my-phone.tailnet.ts.net")
    }

    func testSelfWithoutTailscaleAddressIsNotOnTailnet() {
        XCTAssertThrowsError(
            try TailscaleStatusParser.parse(Data(DiscoveryFixtures.selfWithoutTailscaleAddressJSON.utf8))
        ) { error in
            XCTAssertEqual(error as? DiscoveryError, .notOnTailnet)
        }
    }
}
