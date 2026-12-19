import XCTest
@testable import MacroidApp

final class MenuBarPresentationTests: XCTestCase {
    func testInlineStatusPrefersErrorThenActionThenQuickAction() {
        XCTAssertEqual(
            MenuBarPresentation.inlineStatus(
                lastError: "Tailscale is not running.",
                lastActionMessage: "Clipboard pushed to the paired phone.",
                lastQuickActionMessage: "Lock Mac succeeded"
            ),
            MenuBarPresentation.InlineStatus(text: "Tailscale is not running.", isError: true)
        )
        XCTAssertEqual(
            MenuBarPresentation.inlineStatus(
                lastError: nil,
                lastActionMessage: "Clipboard pushed to the paired phone.",
                lastQuickActionMessage: "Lock Mac succeeded"
            ),
            MenuBarPresentation.InlineStatus(text: "Clipboard pushed to the paired phone.", isError: false)
        )
        XCTAssertEqual(
            MenuBarPresentation.inlineStatus(
                lastError: nil,
                lastActionMessage: nil,
                lastQuickActionMessage: "Lock Mac succeeded"
            ),
            MenuBarPresentation.InlineStatus(text: "Lock Mac succeeded", isError: false)
        )
        XCTAssertNil(
            MenuBarPresentation.inlineStatus(
                lastError: nil,
                lastActionMessage: nil,
                lastQuickActionMessage: nil
            )
        )
    }

    func testQuickActionsSummaryOmitsWhenNothingIsAllowed() {
        XCTAssertNil(MenuBarPresentation.quickActionsSummary(grantedDisplayNames: []))
        XCTAssertEqual(
            MenuBarPresentation.quickActionsSummary(grantedDisplayNames: ["Lock Mac", "Pause Media"]),
            "Allowed: Lock Mac · Pause Media"
        )
    }

    func testPairingIsPrimaryOnlyWhenUnpaired() {
        XCTAssertTrue(MenuBarPresentation.pairingIsPrimaryAction(hasPairedPeer: false))
        XCTAssertFalse(MenuBarPresentation.pairingIsPrimaryAction(hasPairedPeer: true))
    }
}
