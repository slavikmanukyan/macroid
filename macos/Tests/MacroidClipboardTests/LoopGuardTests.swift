import XCTest
import MacroidProtocol
@testable import MacroidClipboard

final class LoopGuardTests: XCTestCase {
    func testSuppressesRemoteApplyEcho() {
        var loopGuard = LoopGuard()
        let hash = ClipboardDigest.sha256(of: "hello")
        XCTAssertTrue(loopGuard.shouldEmitLocalChange(hash))
        loopGuard.noteRemoteApply(hash)
        XCTAssertFalse(loopGuard.shouldEmitLocalChange(hash))
    }

    func testAllowsRecopyAfterDistinctLocalChange() {
        var loopGuard = LoopGuard()
        let hello = ClipboardDigest.sha256(of: "hello")
        let world = ClipboardDigest.sha256(of: "world")

        // A copied hello; B applied it.
        loopGuard.noteRemoteApply(hello)
        XCTAssertFalse(loopGuard.shouldEmitLocalChange(hello), "echo of remote apply")

        // Distinct local copy of world clears suppression.
        XCTAssertTrue(loopGuard.shouldEmitLocalChange(world))
        XCTAssertNil(loopGuard.lastRemoteAppliedHash)

        // A→B→A style re-copy of hello must emit.
        XCTAssertTrue(loopGuard.shouldEmitLocalChange(hello))
    }

    func testDoesNotTreatUnrelatedHashAsSuppressed() {
        var loopGuard = LoopGuard()
        loopGuard.noteRemoteApply(ClipboardDigest.sha256(of: "from-phone"))
        XCTAssertTrue(loopGuard.shouldEmitLocalChange(ClipboardDigest.sha256(of: "typed-on-mac")))
    }

    func testUnsyncedLocalChangeClearsSuppression() {
        var loopGuard = LoopGuard()
        let hello = ClipboardDigest.sha256(of: "hello")
        loopGuard.noteRemoteApply(hello)
        loopGuard.noteUnsyncedLocalChange()
        XCTAssertNil(loopGuard.lastRemoteAppliedHash)
        XCTAssertTrue(loopGuard.shouldEmitLocalChange(hello), "re-copy after a skipped secret must emit")
    }
}
