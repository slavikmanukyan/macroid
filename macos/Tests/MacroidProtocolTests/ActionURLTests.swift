import XCTest
@testable import MacroidProtocol

final class ActionURLTests: XCTestCase {
    func testAllowsHTTPAndHTTPS() {
        XCTAssertTrue(ActionURL.isAllowed("https://example.com/docs"))
        XCTAssertTrue(ActionURL.isAllowed("http://example.com"))
    }

    func testRejectsDisallowedSchemes() {
        XCTAssertFalse(ActionURL.isAllowed("file:///tmp/notes.txt"))
        XCTAssertFalse(ActionURL.isAllowed("javascript:alert(1)"))
        XCTAssertFalse(ActionURL.isAllowed("ssh://example.com"))
        XCTAssertFalse(ActionURL.isAllowed("macroid://pair"))
        XCTAssertFalse(ActionURL.isAllowed("ftp://example.com"))
        XCTAssertFalse(ActionURL.isAllowed("smb://example.com/share"))
        XCTAssertFalse(ActionURL.isAllowed("tel:+15555550100"))
        XCTAssertFalse(ActionURL.isAllowed("data:text/html,hi"))
        XCTAssertFalse(ActionURL.isAllowed("about:blank"))
        XCTAssertFalse(ActionURL.isAllowed("http://example.com/\u{0000}"))
    }

    func testRejectsMissingHostAndWhitespace() {
        XCTAssertFalse(ActionURL.isAllowed("https://"))
        XCTAssertFalse(ActionURL.isAllowed(" https://example.com"))
        XCTAssertFalse(ActionURL.isAllowed("https://example.com/foo bar"))
    }
}
