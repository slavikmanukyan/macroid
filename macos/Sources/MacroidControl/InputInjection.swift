import Foundation
import MacroidProtocol

public enum InputInjectionError: Error, Equatable, Sendable {
    case permissionDenied
    case invalidEvent
    case injectionFailed
}

/// Host-side pointer and keyboard injection. Tests inject a fake.
public protocol InputInjecting: Sendable {
    func hasPermission() -> Bool
    func requestPermission() -> Bool
    func injectPointer(_ event: ScreenPointer) throws
    func injectKey(_ event: ScreenKey) throws
    /// Posts mouse-up for any button this injector still holds down.
    func releaseHeldButtons()
}

public enum ScreenControlPermissionCopy: Sendable {
    public static let disabled =
        "Screen control is off. Turn on Allow screen control before a paired phone can click or type on this Mac."
    public static let missing =
        "Accessibility is off. Grant it in System Settings → Privacy & Security → Accessibility so the paired phone can control this Mac."
    public static let granted = "Accessibility is granted. The paired phone can control this Mac while viewing the screen."
    public static let active = "The paired phone is controlling this Mac."
}

public enum ScreenControlMapping: Sendable {
    public static func displayPoint(
        x: Double,
        y: Double,
        originX: Double,
        originY: Double,
        width: Double,
        height: Double
    ) -> (x: Double, y: Double) {
        let clampedX = min(1, max(0, x))
        let clampedY = min(1, max(0, y))
        let safeWidth = max(width, 1)
        let safeHeight = max(height, 1)
        return (
            originX + clampedX * (safeWidth - 1),
            originY + clampedY * (safeHeight - 1)
        )
    }
}

public enum ScreenKeyMapping: Sendable {
    /// Layout-independent named keys. Printable characters use the Unicode path.
    public static func virtualKeyCode(for key: String) -> UInt16? {
        namedKeys[key] ?? namedKeys[key.lowercased()]
    }

    public static func isPrintableCharacter(_ key: String) -> Bool {
        key.count == 1 && virtualKeyCode(for: key) == nil
    }

    private static let namedKeys: [String: UInt16] = [
        "Enter": 36, "Return": 36,
        "Tab": 48,
        "Space": 49, " ": 49,
        "Backspace": 51, "Delete": 51,
        "Escape": 53, "Esc": 53,
        "ArrowLeft": 123, "Left": 123,
        "ArrowRight": 124, "Right": 124,
        "ArrowDown": 125, "Down": 125,
        "ArrowUp": 126, "Up": 126,
        "Home": 115,
        "End": 119,
        "PageUp": 116,
        "PageDown": 121,
        "ForwardDelete": 117
    ]
}

public enum ScreenUnicodeChunks: Sendable {
    /// `CGEventKeyboardSetUnicodeString` truncates past this many UTF-16 units.
    public static let maxUTF16UnitsPerEvent = 20

    /// Splits `text` into UTF-16 slices of at most `maxUTF16UnitsPerEvent`,
    /// without breaking a surrogate pair across slices.
    public static func utf16Slices(of text: String) -> [[UInt16]] {
        let units = Array(text.utf16)
        var slices: [[UInt16]] = []
        var index = 0
        while index < units.count {
            var end = min(index + maxUTF16UnitsPerEvent, units.count)
            if end < units.count, end > index, isLeadSurrogate(units[end - 1]) {
                end -= 1
            }
            if end == index {
                end = min(index + 2, units.count)
            }
            slices.append(Array(units[index..<end]))
            index = end
        }
        return slices
    }

    private static func isLeadSurrogate(_ unit: UInt16) -> Bool {
        (0xD800...0xDBFF).contains(unit)
    }
}
