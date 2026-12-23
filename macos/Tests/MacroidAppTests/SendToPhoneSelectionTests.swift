import AppKit
import XCTest
@testable import MacroidApp

final class SendToPhoneSelectionTests: XCTestCase {
    func testReadsFileURLsAndIgnoresFolders() throws {
        let root = FileManager.default.temporaryDirectory.appendingPathComponent(
            "macroid-send-to-phone-\(UUID().uuidString)",
            isDirectory: true
        )
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }

        let file = root.appendingPathComponent("notes.txt")
        try Data("hello".utf8).write(to: file)
        let folder = root.appendingPathComponent("Folder", isDirectory: true)
        try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)

        let pasteboard = NSPasteboard.withUniqueName()
        pasteboard.clearContents()
        XCTAssertTrue(pasteboard.writeObjects([file as NSURL, folder as NSURL]))

        let urls = SendToPhoneSelection.fileURLs(from: pasteboard)
        XCTAssertEqual(urls.map(\.lastPathComponent), ["notes.txt"])
    }

    func testEmptyPasteboardReturnsNoFiles() {
        let pasteboard = NSPasteboard.withUniqueName()
        pasteboard.clearContents()
        XCTAssertTrue(SendToPhoneSelection.fileURLs(from: pasteboard).isEmpty)
    }
}
