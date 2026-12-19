import XCTest
@testable import MacroidProtocol

final class JSONLimitsTests: XCTestCase {
    func testAllowsProtocolDepth() throws {
        let raw = """
            {"version":1,"payload":{"limits":{"maxClipboardBytes":1048576}}}
            """
        XCTAssertNoThrow(try JSONLimits.assertSafe(Data(raw.utf8)))
        XCTAssertLessThanOrEqual(JSONLimits.measuredDepth(of: Data(raw.utf8)), JSONLimits.maxDepth)
    }

    func testRejectsDeepNesting() {
        let nested = String(repeating: "{\"a\":", count: 40) + "1" + String(repeating: "}", count: 40)
        XCTAssertThrowsError(try JSONLimits.assertSafe(Data(nested.utf8)))
        XCTAssertThrowsError(try MacroidJSON.decode(AnyEnvelope.self, from: Data(nested.utf8)))
    }

    func testBracesInsideStringsDoNotCount() throws {
        let raw = "{\"text\":\"{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{{\"}"
        XCTAssertNoThrow(try JSONLimits.assertSafe(Data(raw.utf8)))
        XCTAssertEqual(JSONLimits.measuredDepth(of: Data(raw.utf8)), 1)
    }
}
