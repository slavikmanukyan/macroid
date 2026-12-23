import XCTest
@testable import MacroidApp
import MacroidProtocol

final class PhoneFileTreeTests: XCTestCase {
    func testUnlistedRootsHaveUnknownContent() {
        let roots = PhoneFileTree.roots(listings: [:], supportsBrowse: false)
        XCTAssertEqual(roots.map(\.name), ["Downloads", "Documents", "Pictures", "Movies"])
        XCTAssertTrue(roots.allSatisfy { $0.hasItems == nil && $0.folderStatus == nil })
    }

    func testListedFolderReportsEmptyOrItemCount() {
        let listings: [String: [FileListEntry]] = [
            "Downloads": [
                FileListEntry(name: "notes.txt", directory: false, byteLength: 12),
                FileListEntry(name: "Inbox", directory: true)
            ],
            "Documents": []
        ]
        let roots = PhoneFileTree.roots(listings: listings, supportsBrowse: true)
        let downloads = roots.first { $0.name == "Downloads" }
        let documents = roots.first { $0.name == "Documents" }
        XCTAssertEqual(downloads?.hasItems, true)
        XCTAssertEqual(downloads?.folderStatus, "2 items")
        XCTAssertEqual(downloads?.children.map(\.path), ["Downloads/notes.txt", "Downloads/Inbox"])
        XCTAssertEqual(documents?.hasItems, false)
        XCTAssertEqual(documents?.folderStatus, "Empty")
    }
}
