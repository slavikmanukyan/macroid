#if os(macOS)
import AppKit
import XCTest
import MacroidProtocol
@testable import MacroidClipboard

/// Smoke tests against an isolated pasteboard so CI never touches `.general`.
final class UniquePasteboardSmokeTests: XCTestCase {
    private var pasteboard: NSPasteboard!

    override func setUp() {
        super.setUp()
        pasteboard = NSPasteboard.withUniqueName()
    }

    override func tearDown() {
        pasteboard.releaseGlobally()
        pasteboard = nil
        super.tearDown()
    }

    func testWriteAndReadOnUniquePasteboard() throws {
        let controller = PasteboardController(
            pasteboard: pasteboard,
            localDeviceId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            remoteDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        let snapshot = ClipboardDigest.snapshot(of: "unique-pasteboard")
        try controller.write(
            snapshot,
            updatedAt: Date(timeIntervalSince1970: 2_000),
            sourceDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        XCTAssertEqual(pasteboard.string(forType: .string), "unique-pasteboard")
        XCTAssertEqual(controller.currentAllowedSnapshot()?.sha256, snapshot.sha256)
        XCTAssertEqual(controller.lastRemoteAppliedHash, snapshot.sha256)
    }

    func testSystemPasteboardAdapterRoundTrip() {
        let adapter = SystemPasteboard(pasteboard)
        adapter.clearContents()
        XCTAssertTrue(adapter.setString("adapter-text", forType: PasteboardTypes.utf8PlainText))
        XCTAssertEqual(adapter.string(forType: PasteboardTypes.utf8PlainText), "adapter-text")
        XCTAssertTrue(adapter.typeIdentifiers.contains(PasteboardTypes.utf8PlainText)
            || adapter.string(forType: PasteboardTypes.utf8PlainText) == "adapter-text")
    }

    func testUniquePasteboardDoesNotMatchGeneralChangeCountIdentity() {
        // Unique pasteboards are distinct objects from `.general`.
        XCTAssertNotEqual(pasteboard.name, NSPasteboard.general.name)
    }

    func testApplyInboundDoesNotEchoOnRealPasteboardPoll() {
        let controller = PasteboardController(
            pasteboard: pasteboard,
            localDeviceId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            remoteDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        let emitted = TextBox()
        controller.onLocalChange = { emitted.append($0.text) }

        let inbound = InboundClipboard(
            update: try! ClipboardUpdate.utf8Text("from-phone"),
            timestamp: Date(),
            sourceDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        XCTAssertEqual(controller.applyInbound(inbound), .applied)
        controller.poll()
        XCTAssertTrue(emitted.values.isEmpty, "NSPasteboard echo of applyInbound must be suppressed")
        XCTAssertEqual(pasteboard.string(forType: .string), "from-phone")
    }
}

private final class TextBox: @unchecked Sendable {
    private let lock = NSLock()
    private var storage: [String] = []

    var values: [String] {
        lock.lock()
        defer { lock.unlock() }
        return storage
    }

    func append(_ text: String) {
        lock.lock()
        storage.append(text)
        lock.unlock()
    }
}
#endif
