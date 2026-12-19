import XCTest
@testable import MacroidProtocol

final class ClipboardImageTests: XCTestCase {
    private let png = Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg==")!

    func testGoldenPngDigest() {
        XCTAssertEqual(
            ClipboardDigest.sha256(of: png),
            "ebf4f635a17d10d6eb46ba680b70142419aa3220f228001a036d311a22ee9d2a"
        )
        XCTAssertEqual(png.count, 67)
    }

    func testSplitAndAssembleSingleChunk() throws {
        let chunks = try ClipboardImageChunks.split(
            data: png,
            mimeType: "image/png",
            width: 1,
            height: 1
        )
        XCTAssertEqual(chunks.count, 1)
        try chunks[0].validateChunkInvariants()
        var assembler = ClipboardImageAssembler()
        let transfer = try assembler.ingest(
            chunks[0],
            timestamp: Date(),
            sourceDeviceId: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        )
        XCTAssertTrue(transfer.isComplete)
        XCTAssertEqual(try transfer.assembled(), png)
    }

    func testHTMLUpdateValidatesDigest() throws {
        let update = try ClipboardUpdate.utf8Text("hello", html: "<b>hello</b>")
        XCTAssertEqual(update.htmlByteLength, 12)
        XCTAssertNoThrow(try update.validateInvariants())
    }
}
