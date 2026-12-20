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
    /// US ANSI virtual key codes for named keys and unshifted characters.
    public static func virtualKeyCode(for key: String) -> UInt16? {
        namedKeys[key] ?? namedKeys[key.lowercased()] ?? characterKeys[key.lowercased()]
    }

    public static func needsShift(for key: String) -> Bool {
        guard key.count == 1, let scalar = key.unicodeScalars.first else { return false }
        return CharacterSet.uppercaseLetters.contains(scalar) || shiftedCharacters.contains(key)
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

    private static let characterKeys: [String: UInt16] = [
        "a": 0, "s": 1, "d": 2, "f": 3, "h": 4, "g": 5, "z": 6, "x": 7, "c": 8, "v": 9,
        "b": 11, "q": 12, "w": 13, "e": 14, "r": 15, "y": 16, "t": 17,
        "1": 18, "2": 19, "3": 20, "4": 21, "6": 22, "5": 23, "=": 24, "9": 25, "7": 26,
        "-": 27, "8": 28, "0": 29, "]": 30, "o": 31, "u": 32, "[": 33, "i": 34, "p": 35,
        "l": 37, "j": 38, "'": 39, "k": 40, ";": 41, "\\": 42, ",": 43, "/": 44, "n": 45,
        "m": 46, ".": 47, "`": 50
    ]

    private static let shiftedCharacters: Set<String> = [
        "!", "@", "#", "$", "%", "^", "&", "*", "(", ")", "_", "+", "{", "}", "|",
        ":", "\"", "<", ">", "?", "~"
    ]
}
