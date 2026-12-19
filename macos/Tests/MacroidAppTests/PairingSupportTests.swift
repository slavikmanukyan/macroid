import AppKit
import XCTest
@testable import MacroidApp
import MacroidProtocol

final class PairingSupportTests: XCTestCase {
    func testRandomCodeIsSixDigitsIncludingLeadingZerosShape() {
        for _ in 0..<40 {
            let code = PairingSupport.randomCode()
            XCTAssertTrue(PairingSupport.isValidCode(code), "unexpected code shape")
            XCTAssertEqual(code.count, MacroidConstants.pairingCodeDigits)
        }
    }

    func testURIUsesProtocolPairLinkAndGenericMagicDNS() {
        let deviceId = LowercaseUUID(string: "11111111-1111-4111-8111-111111111111")!
        let uri = PairingSupport.uri(
            host: "my-mac.tailnet.ts.net",
            port: 17_490,
            code: "482917",
            deviceId: deviceId,
            deviceName: "Studio Mac"
        )
        XCTAssertTrue(uri.hasPrefix("macroid://pair?"))
        XCTAssertTrue(uri.contains("v=1"))
        XCTAssertTrue(uri.contains("host=my-mac.tailnet.ts.net"))
        XCTAssertTrue(uri.contains("port=17490"))
        XCTAssertTrue(uri.contains("code=482917"))
        XCTAssertTrue(uri.contains("deviceId=11111111-1111-4111-8111-111111111111"))
        XCTAssertTrue(uri.contains("name=Studio%20Mac") || uri.contains("name=Studio+Mac"))
        XCTAssertFalse(uri.contains("deviceName="))
        XCTAssertEqual(PairingSupport.deviceName(from: uri), "Studio Mac")
        XCTAssertEqual(
            PairingSupport.deviceName(
                from: "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111&deviceName=Studio%20Mac"
            ),
            "Studio Mac"
        )
    }

    func testSessionUsesProtocolTTL() {
        let now = Date(timeIntervalSince1970: 1_700_000_000)
        let session = PairingSupport.session(
            host: "my-mac.tailnet.ts.net",
            port: MacroidConstants.defaultPort,
            deviceId: LowercaseUUID(),
            deviceName: "Mac",
            code: "000042",
            now: now
        )
        XCTAssertEqual(session.code, "000042")
        XCTAssertEqual(session.remainingSeconds(at: now), Int(MacroidConstants.pairingTTLSeconds))
        XCTAssertFalse(session.isExpired(at: now))
        XCTAssertTrue(session.isExpired(at: now.addingTimeInterval(MacroidConstants.pairingTTLSeconds)))
        XCTAssertTrue(session.hostIsMagicDNS)
    }

    func testCountdownLabelFormatsMinutesAndSeconds() {
        XCTAssertEqual(PairingSupport.countdownLabel(remainingSeconds: 300), "5:00")
        XCTAssertEqual(PairingSupport.countdownLabel(remainingSeconds: 61), "1:01")
        XCTAssertEqual(PairingSupport.countdownLabel(remainingSeconds: 0), "0:00")
    }

    func testQRImageRendersPairURI() {
        let image = QRCodeImage.nsImage(
            from: "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917&deviceId=11111111-1111-4111-8111-111111111111"
        )
        XCTAssertNotNil(image)
        XCTAssertEqual(image?.size.width, 220)
    }
}
