import XCTest
@testable import MacroidControl
import MacroidProtocol

final class ScreenControlMappingTests: XCTestCase {
    func testNormalizedPointMapsOntoDisplayBounds() {
        let mapped = ScreenControlMapping.displayPoint(
            x: 0.5,
            y: 0.25,
            originX: 0,
            originY: 0,
            width: 1920,
            height: 1080
        )
        XCTAssertEqual(mapped.x, 959.5, accuracy: 0.001)
        XCTAssertEqual(mapped.y, 269.75, accuracy: 0.001)
    }

    func testNamedAndLetterKeysResolveToVirtualCodes() {
        XCTAssertEqual(ScreenKeyMapping.virtualKeyCode(for: "Enter"), 36)
        XCTAssertEqual(ScreenKeyMapping.virtualKeyCode(for: "a"), 0)
        XCTAssertEqual(ScreenKeyMapping.virtualKeyCode(for: "A"), 0)
        XCTAssertTrue(ScreenKeyMapping.needsShift(for: "A"))
        XCTAssertFalse(ScreenKeyMapping.needsShift(for: "a"))
        XCTAssertNil(ScreenKeyMapping.virtualKeyCode(for: "🙂"))
    }

    func testPointerAndKeyValidation() {
        XCTAssertTrue(ScreenPointer(action: .click, x: 0, y: 1).isValid)
        XCTAssertFalse(ScreenPointer(action: .click, x: 1.2, y: 0.2).isValid)
        XCTAssertTrue(ScreenKey(action: .press, key: "Enter").isValid)
        XCTAssertTrue(ScreenKey(action: .press, text: "hello").isValid)
        XCTAssertFalse(ScreenKey(action: .press).isValid)
    }
}
