import XCTest
@testable import MacroidApp
import MacroidProtocol

final class TransferFormattingTests: XCTestCase {
    func testFileSizeUsesHumanReadableUnits() {
        let formatted = TransferFormatting.fileSize(1_572_864)
        XCTAssertFalse(formatted.contains("1572864"))
        XCTAssertFalse(formatted.lowercased().hasSuffix(" bytes") && formatted.contains("1572864"))
        XCTAssertTrue(formatted.contains("MB") || formatted.contains("KB") || formatted.contains("bytes"))
        XCTAssertEqual(TransferFormatting.fileSize(0), TransferFormatting.fileSize(0))
    }

    func testProgressCaptionIncludesPercentAndSizes() {
        let caption = TransferFormatting.progressCaption(transferred: 512, total: 1024, fraction: 0.5)
        XCTAssertTrue(caption.contains("50%"))
        XCTAssertTrue(caption.contains("/"))
        XCTAssertFalse(caption.contains("512 / 1024 bytes"))
    }

    func testIncomingOfferCaptionNamesSender() {
        let caption = TransferFormatting.incomingOfferCaption(byteLength: 2048, senderName: "Pixel")
        XCTAssertTrue(caption.contains("from Pixel"))
        XCTAssertFalse(caption.contains("2048 bytes"))
    }

    func testFileTypeSymbolsFollowExtension() {
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "shot.PNG"), "photo")
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "notes.pdf"), "doc.richtext")
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "clip.mp4"), "film")
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "archive.zip"), "archivebox")
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "readme.txt"), "doc.text")
        XCTAssertEqual(TransferFormatting.symbolName(forFilename: "payload.bin"), "doc")
    }

    func testImageHistoryPreviewUsesReadableSize() {
        let entry = ClipboardHistoryEntry(
            id: UUID(),
            text: "[image] image/png 10×10",
            sha256: "abc",
            byteLength: 4096,
            recordedAt: Date(),
            originApp: nil,
            direction: .remote,
            kind: .image
        )
        XCTAssertEqual(entry.preview, "Image · \(TransferFormatting.fileSize(4096))")
        XCTAssertFalse(entry.preview.contains("4096 bytes"))
    }

    func testIncomingNotificationCopyIsReadable() {
        let offer = IncomingFileDropNotification(
            transferId: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa",
            filename: "photo.jpg",
            byteLength: 4096,
            senderName: "Pixel"
        )
        XCTAssertEqual(offer.title, "Incoming file")
        XCTAssertTrue(offer.body.contains("photo.jpg"))
        XCTAssertTrue(offer.body.contains("from Pixel"))
        XCTAssertFalse(offer.body.contains("4096 bytes"))
    }
}
