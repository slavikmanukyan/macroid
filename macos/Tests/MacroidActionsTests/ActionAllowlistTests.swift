import XCTest
@testable import MacroidActions
import MacroidProtocol

final class ActionAllowlistTests: XCTestCase {
    func testDefaultDeny() {
        let allowlist = ActionAllowlist.denyAll
        for action in QuickAction.allCases {
            XCTAssertFalse(allowlist.isAllowed(action))
        }
        XCTAssertFalse(allowlist.isAllowed(rawAction: "run_shell"))
    }

    func testIgnoresUnknownNamesWhenConstructed() {
        let allowlist = ActionAllowlist(granted: ["lock_mac", "run_shell"])
        XCTAssertTrue(allowlist.isAllowed(.lockMac))
        XCTAssertFalse(allowlist.isAllowed(rawAction: "run_shell"))
        XCTAssertEqual(allowlist.sortedGranted, ["lock_mac"])
    }
}
