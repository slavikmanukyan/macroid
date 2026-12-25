import AppKit
import XCTest
@testable import MacroidApp

final class PermissionGuideTests: XCTestCase {
    private let size = CGSize(width: 314, height: 200)
    private let screen = CGRect(x: 0, y: 0, width: 1440, height: 900)

    func testPrefersFreeSpaceBesideSettings() {
        for (x, symbol) in [(50, "arrow.left"), (650, "arrow.right")] {
            let window = CGRect(x: x, y: 100, width: 720, height: 640)
            let result = GuidePlacement.beside(window, in: screen, size: size)
            XCTAssertEqual(result.arrow, symbol)
            XCTAssertTrue(screen.contains(result.frame))
            XCTAssertFalse(result.frame.intersects(window))
        }
    }

    func testDisplayAboveOrLeftOfPrimary() {
        let display = CGRect(x: -1050, y: 950, width: 1000, height: 850)
        let window = CGRect(x: -940, y: 1220, width: 820, height: 550)
        let result = GuidePlacement.beside(window, in: display, size: size)
        XCTAssertEqual(result.arrow, "arrow.up")
        XCTAssertTrue(display.contains(result.frame))
        XCTAssertFalse(result.frame.intersects(window))
    }

    func testFullScreenLeavesRightHandControlsClear() {
        let result = GuidePlacement.beside(screen, in: screen, size: size)
        XCTAssertTrue(screen.contains(result.frame))
        XCTAssertLessThan(result.frame.maxX, screen.midX)
    }

    @MainActor
    func testDragOnlyExportsFileURL() throws {
        let app = URL(fileURLWithPath: "/Applications/Macroid Demo.app")
        let item = DraggableAppIcon.pasteboardItem(for: app)
        XCTAssertEqual(item.types, [.fileURL])
        let value = try XCTUnwrap(item.string(forType: .fileURL))
        XCTAssertEqual(URL(string: value), app)
    }

    func testOnlyPrivacyListsOfferTheInstalledBundle() {
        let app = URL(fileURLWithPath: "/Applications/Macroid.app")
        XCTAssertEqual(GuidedPermission.accessibility.dragURL(for: app), app)
        XCTAssertEqual(GuidedPermission.screenRecording.dragURL(for: app), app)
        XCTAssertNil(GuidedPermission.notifications.dragURL(for: app))
        for path in ["/Volumes/Macroid/Macroid.app", "/tmp/AppTranslocation/d/Macroid.app", "/tmp/Macroid"] {
            XCTAssertNil(GuidedPermission.accessibility.dragURL(for: URL(fileURLWithPath: path)))
        }
    }
}
