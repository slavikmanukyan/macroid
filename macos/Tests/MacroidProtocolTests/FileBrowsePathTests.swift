import XCTest
@testable import MacroidProtocol

final class FileBrowsePathTests: XCTestCase {
    func testSanitizeAllowsRootAndNestedPaths() {
        XCTAssertEqual(FileBrowsePath.sanitize(""), "")
        XCTAssertEqual(FileBrowsePath.sanitize("Downloads"), "Downloads")
        XCTAssertEqual(FileBrowsePath.sanitize("Downloads/notes.txt"), "Downloads/notes.txt")
    }

    func testSanitizeRejectsTraversalAndAbsolutePaths() {
        XCTAssertNil(FileBrowsePath.sanitize(".."))
        XCTAssertNil(FileBrowsePath.sanitize("Downloads/../secret"))
        XCTAssertNil(FileBrowsePath.sanitize("/Downloads"))
        XCTAssertNil(FileBrowsePath.sanitize("Downloads\\notes.txt"))
        XCTAssertNil(FileBrowsePath.sanitize("Downloads//notes.txt"))
    }

    func testParentAndJoin() {
        XCTAssertEqual(FileBrowsePath.parent(of: "Downloads/notes.txt"), "Downloads")
        XCTAssertEqual(FileBrowsePath.parent(of: "Downloads"), "")
        XCTAssertEqual(FileBrowsePath.joining("Downloads", "notes.txt"), "Downloads/notes.txt")
        XCTAssertNil(FileBrowsePath.joining("Downloads", "../secret.txt"))
    }
}
