import Foundation
import MacroidProtocol
import XCTest
@testable import MacroidDiscovery

final class PairingPayloadTests: XCTestCase {
    private let deviceId = LowercaseUUID(string: "11111111-1111-4111-8111-111111111111")!

    func testBuildsQRFromSelfPreferringMagicDNS() throws {
        let selfNode = TailscaleSelf(
            hostname: "my-mac",
            dnsName: "my-mac.tailnet.ts.net.",
            tailscaleIPs: ["100.64.0.10", "fd7a:115c:a1e0::10"],
            online: true
        )
        let qr = try PairingPayload.makeQR(
            from: selfNode,
            pairingCode: "482917",
            deviceId: deviceId
        )
        XCTAssertEqual(qr.host, "my-mac.tailnet.ts.net")
        XCTAssertEqual(qr.port, 17_490)
        XCTAssertEqual(qr.pairingCode, "482917")
        XCTAssertEqual(qr.version, 1)
    }

    func testURIRoundTrip() throws {
        let qr = PairingQR(
            host: "my-mac.tailnet.ts.net",
            pairingCode: "482917",
            deviceId: deviceId
        )
        let uri = try PairingPayload.uriString(from: qr)
        XCTAssertTrue(uri.hasPrefix("macroid://pair?"))
        XCTAssertTrue(uri.contains("host=my-mac.tailnet.ts.net"))
        XCTAssertTrue(uri.contains("code=482917"))

        let parsed = try PairingPayload.parse(uri)
        XCTAssertEqual(parsed.host, qr.host)
        XCTAssertEqual(parsed.port, qr.port)
        XCTAssertEqual(parsed.pairingCode, qr.pairingCode)
        XCTAssertEqual(parsed.deviceId, qr.deviceId)
        XCTAssertEqual(parsed.version, 1)
    }

    func testURITrimsTrailingDotOnHost() throws {
        let parsed = try PairingPayload.parse(
            "macroid://pair?v=1&host=my-mac.tailnet.ts.net.&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
        )
        XCTAssertEqual(parsed.host, "my-mac.tailnet.ts.net")
    }

    func testJSONRoundTrip() throws {
        let qr = PairingQR(
            host: "100.64.0.10",
            pairingCode: "000042",
            deviceId: deviceId
        )
        let data = try PairingPayload.jsonData(from: qr)
        let parsed = try PairingPayload.parseJSON(data)
        XCTAssertEqual(parsed, qr)
    }

    func testIPv6URIRoundTrip() throws {
        let qr = PairingQR(
            host: "fd7a:115c:a1e0::10",
            pairingCode: "482917",
            deviceId: deviceId
        )
        let parsed = try PairingPayload.parse(try PairingPayload.uriString(from: qr))
        XCTAssertEqual(parsed.host, "fd7a:115c:a1e0::10")
    }

    func testRejectsInvalidHostsAndCodes() {
        XCTAssertThrowsError(
            try PairingPayload.parse(
                "macroid://pair?v=1&host=100.63.0.10&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
            )
        )
        XCTAssertThrowsError(
            try PairingPayload.parse(
                "macroid://pair?v=1&host=100.128.0.10&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
            )
        )
        XCTAssertThrowsError(
            try PairingPayload.parse(
                "macroid://pair?v=1&host=100.64.0.999&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
            )
        )
        XCTAssertThrowsError(
            try PairingPayload.parse(
                "macroid://pair?v=1&host=fd7a:115c:a1e0:not-valid&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
            )
        )
        XCTAssertThrowsError(
            try PairingPayload.parse(
                "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=48291&deviceId=11111111-1111-4111-8111-111111111111"
            )
        )
        XCTAssertThrowsError(
            try PairingPayload.parse("https://example.com/pair")
        )
        XCTAssertFalse(PairingPayload.isPairingCode("１２３４５６"))
        XCTAssertFalse(PairingPayload.isPairingCode("48291a"))
        XCTAssertTrue(PairingPayload.isPairingCode("000042"))
    }

    func testFallsBackToCgnatWhenMagicDNSMissing() throws {
        let selfNode = TailscaleSelf(
            hostname: "my-mac",
            dnsName: "my-mac.local",
            tailscaleIPs: ["100.63.0.10", "100.64.0.999", "100.64.0.10"],
            online: true
        )
        XCTAssertEqual(try PairingPayload.pairingHost(from: selfNode), "100.64.0.10")
    }
}
