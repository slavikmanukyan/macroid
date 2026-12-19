import XCTest
@testable import MacroidApp
import MacroidProtocol

final class ClipboardHistoryTests: XCTestCase {
    func testCapsAtTwentyNonSensitiveEntries() {
        var history = ClipboardHistory()
        for index in 0..<25 {
            let text = "clip-\(index)"
            let snapshot = ClipboardDigest.snapshot(of: text)
            history.record(snapshot: snapshot, direction: .local)
        }
        XCTAssertEqual(history.entries.count, ClipboardHistory.capacity)
        XCTAssertEqual(history.entries.first?.text, "clip-24")
        XCTAssertEqual(history.entries.last?.text, "clip-5")
    }

    func testSkipsSensitiveAndEmptyAndDuplicateHead() {
        var history = ClipboardHistory()
        let hello = ClipboardDigest.snapshot(of: "hello")
        history.record(snapshot: hello, sensitive: true, direction: .remote)
        XCTAssertTrue(history.entries.isEmpty)

        history.record(snapshot: ClipboardDigest.snapshot(of: ""), direction: .local)
        XCTAssertTrue(history.entries.isEmpty)

        history.record(snapshot: hello, direction: .local)
        history.record(snapshot: hello, direction: .manualPush)
        XCTAssertEqual(history.entries.count, 1)
    }

    func testClearRemovesEntries() {
        var history = ClipboardHistory()
        history.record(snapshot: ClipboardDigest.snapshot(of: "hello"), direction: .local)
        history.clear()
        XCTAssertTrue(history.entries.isEmpty)
    }
}
