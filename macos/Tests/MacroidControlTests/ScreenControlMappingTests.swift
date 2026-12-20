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

    func testNamedKeysResolveToVirtualCodesAndPrintableCharactersDoNot() {
        XCTAssertEqual(ScreenKeyMapping.virtualKeyCode(for: "Enter"), 36)
        XCTAssertEqual(ScreenKeyMapping.virtualKeyCode(for: "Backspace"), 51)
        XCTAssertNil(ScreenKeyMapping.virtualKeyCode(for: "a"))
        XCTAssertNil(ScreenKeyMapping.virtualKeyCode(for: "A"))
        XCTAssertNil(ScreenKeyMapping.virtualKeyCode(for: "F5"))
        XCTAssertTrue(ScreenKeyMapping.isPrintableCharacter("a"))
        XCTAssertTrue(ScreenKeyMapping.isPrintableCharacter("🙂"))
        XCTAssertFalse(ScreenKeyMapping.isPrintableCharacter("Enter"))
        XCTAssertFalse(ScreenKeyMapping.isPrintableCharacter("F5"))
        XCTAssertEqual(ScreenKeyMapping.ansiVirtualKeyCode(for: "c"), 8)
        XCTAssertEqual(ScreenKeyMapping.ansiVirtualKeyCode(for: "C"), 8)
        XCTAssertEqual(ScreenKeyMapping.ansiVirtualKeyCode(for: "v"), 9)
        XCTAssertNil(ScreenKeyMapping.ansiVirtualKeyCode(for: "🙂"))
        XCTAssertTrue(ScreenKeyMapping.usesAnsiShortcut(modifiers: [.command]))
        XCTAssertTrue(ScreenKeyMapping.usesAnsiShortcut(modifiers: [.control]))
        XCTAssertFalse(ScreenKeyMapping.usesAnsiShortcut(modifiers: [.shift, .option]))
    }

    func testUnicodeSlicesStayWithinTwentyUnitsAndKeepSurrogatePairs() {
        let ascii = String(repeating: "a", count: 45)
        let asciiSlices = ScreenUnicodeChunks.utf16Slices(of: ascii)
        XCTAssertEqual(asciiSlices.map(\.count), [20, 20, 5])
        XCTAssertEqual(asciiSlices.flatMap { $0 }, Array(ascii.utf16))

        let emoji = String(repeating: "🙂", count: 12)
        let emojiSlices = ScreenUnicodeChunks.utf16Slices(of: emoji)
        XCTAssertTrue(emojiSlices.allSatisfy { $0.count <= 20 })
        XCTAssertEqual(emojiSlices.flatMap { $0 }, Array(emoji.utf16))
        for slice in emojiSlices {
            XCTAssertEqual(slice.count % 2, 0)
            XCTAssertFalse(slice.isEmpty)
            if let last = slice.last {
                XCTAssertFalse((UInt16(0xD800)...UInt16(0xDBFF)).contains(last) && slice.count == 1)
            }
        }
        XCTAssertTrue(emojiSlices.contains { slice in
            slice.count >= 2 && (UInt16(0xD800)...UInt16(0xDBFF)).contains(slice[slice.count - 2])
        })
    }

    func testPointerAndKeyValidation() {
        XCTAssertTrue(ScreenPointer(action: .click, x: 0, y: 1).isValid)
        XCTAssertFalse(ScreenPointer(action: .click, x: 1.2, y: 0.2).isValid)
        XCTAssertTrue(ScreenKey(action: .press, key: "Enter").isValid)
        XCTAssertTrue(ScreenKey(action: .press, text: "hello").isValid)
        XCTAssertFalse(ScreenKey(action: .press).isValid)
    }
}
