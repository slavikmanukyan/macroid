import XCTest
@testable import MacroidProtocol

final class ClipboardLWWTests: XCTestCase {
    private let mac = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private let phone = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"

    func testLaterTimestampWins() {
        let current = ClipboardStamp(
            timestamp: Date(timeIntervalSince1970: 100),
            sourceDeviceId: phone,
            sha256: ClipboardDigest.sha256(of: "phone-copy")
        )
        let incoming = ClipboardStamp(
            timestamp: Date(timeIntervalSince1970: 101),
            sourceDeviceId: mac,
            sha256: ClipboardDigest.sha256(of: "mac-copy")
        )
        XCTAssertEqual(ClipboardLWW.decide(incoming: incoming, current: current), .apply)
        XCTAssertEqual(ClipboardLWW.decide(incoming: current, current: incoming), .stale)
    }

    func testEqualTimestampUsesLexicographicDeviceId() {
        let ts = Date(timeIntervalSince1970: 200)
        let macStamp = ClipboardStamp(
            timestamp: ts,
            sourceDeviceId: mac,
            sha256: ClipboardDigest.sha256(of: "mac-copy")
        )
        let phoneStamp = ClipboardStamp(
            timestamp: ts,
            sourceDeviceId: phone,
            sha256: ClipboardDigest.sha256(of: "phone-copy")
        )
        // phone id > mac id lexicographically
        XCTAssertEqual(ClipboardLWW.decide(incoming: phoneStamp, current: macStamp), .apply)
        XCTAssertEqual(ClipboardLWW.decide(incoming: macStamp, current: phoneStamp), .stale)
    }

    func testSameHashIsDuplicate() {
        let hash = ClipboardDigest.sha256(of: "hello")
        let a = ClipboardStamp(timestamp: Date(timeIntervalSince1970: 1), sourceDeviceId: mac, sha256: hash)
        let b = ClipboardStamp(timestamp: Date(timeIntervalSince1970: 2), sourceDeviceId: phone, sha256: hash)
        XCTAssertEqual(ClipboardLWW.decide(incoming: b, current: a), .duplicate)
    }
}
