import XCTest
@testable import MacroidProtocol

final class ClipboardDigestTests: XCTestCase {
    func testHelloHashMatchesGoldenVector() {
        XCTAssertEqual(
            ClipboardDigest.sha256(of: "hello"),
            "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        XCTAssertEqual(ClipboardDigest.snapshot(of: "hello").byteLength, 5)
    }

    func testEmptyHash() {
        XCTAssertEqual(
            ClipboardDigest.sha256(of: ""),
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
    }

    func testUnicodeByteLengthIsUTF8() {
        let snapshot = ClipboardDigest.snapshot(of: "café ☕")
        XCTAssertEqual(snapshot.byteLength, 9)
        XCTAssertEqual(
            snapshot.sha256,
            "a7e46d54289812af2aa5b08c2fbab5d24bccfc6586df55b187272c8a2a31c85f"
        )
    }

    func testUpdateRejectsHashMismatch() throws {
        var update = try ClipboardUpdate.utf8Text("hello")
        update.sha256 = String(repeating: "a", count: 64)
        XCTAssertThrowsError(try update.validateInvariants()) { error in
            XCTAssertEqual(error as? MacroidProtocolError, .hashMismatch)
        }
    }

    func testLowercaseUUIDRejectsUppercase() {
        XCTAssertNil(LowercaseUUID(string: "550E8400-E29B-41D4-A716-446655440000"))
        XCTAssertNotNil(LowercaseUUID(string: "550e8400-e29b-41d4-a716-446655440000"))
    }
}
