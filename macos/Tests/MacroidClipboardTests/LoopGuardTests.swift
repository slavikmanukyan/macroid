import XCTest
import MacroidProtocol
@testable import MacroidClipboard

final class LoopGuardTests: XCTestCase {
    func testSuppressesEcho() {
        var loopGuard = LoopGuard(capacity: 4)
        let hash = ClipboardDigest.sha256(of: "hello")
        XCTAssertTrue(loopGuard.shouldEmit(hash))
        loopGuard.remember(hash)
        XCTAssertFalse(loopGuard.shouldEmit(hash))
    }

    func testEvictsOldest() {
        var loopGuard = LoopGuard(capacity: 2)
        loopGuard.remember("a")
        loopGuard.remember("b")
        loopGuard.remember("c")
        XCTAssertTrue(loopGuard.shouldEmit("a"))
        XCTAssertFalse(loopGuard.shouldEmit("c"))
    }
}
