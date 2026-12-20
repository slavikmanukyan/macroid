import AppKit
import ApplicationServices
import CoreGraphics
import Foundation
import MacroidProtocol

/// Posts CGEvents to the main display. Requires Accessibility permission.
public final class LiveInputInjector: InputInjecting, @unchecked Sendable {
    private let lock = NSLock()
    private var pressedButtons: [ScreenPointerButton] = []
    private var lastPoint = CGPoint.zero

    public init() {}

    public func hasPermission() -> Bool {
        AXIsProcessTrusted()
    }

    public func requestPermission() -> Bool {
        let options = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
        return AXIsProcessTrustedWithOptions(options)
    }

    public func injectPointer(_ event: ScreenPointer) throws {
        guard hasPermission() else { throw InputInjectionError.permissionDenied }
        guard event.isValid else { throw InputInjectionError.invalidEvent }
        let bounds = CGDisplayBounds(CGMainDisplayID())
        let mapped = ScreenControlMapping.displayPoint(
            x: event.x,
            y: event.y,
            originX: bounds.origin.x,
            originY: bounds.origin.y,
            width: bounds.size.width,
            height: bounds.size.height
        )
        let point = CGPoint(x: mapped.x, y: mapped.y)
        remember(point: point)
        switch event.action {
        case .move:
            let held = currentPressedButton()
            if let held {
                try postMouse(
                    type: mouseDraggedType(held),
                    point: point,
                    button: held,
                    clickCount: 1
                )
            } else {
                try postMouse(type: .mouseMoved, point: point, button: event.resolvedButton, clickCount: 1)
            }
        case .down:
            try postMouse(
                type: mouseDownType(event.resolvedButton),
                point: point,
                button: event.resolvedButton,
                clickCount: event.resolvedClickCount
            )
            noteButtonDown(event.resolvedButton)
        case .up:
            try postMouse(
                type: mouseUpType(event.resolvedButton),
                point: point,
                button: event.resolvedButton,
                clickCount: event.resolvedClickCount
            )
            noteButtonUp(event.resolvedButton)
        case .click:
            try postMouse(type: .mouseMoved, point: point, button: event.resolvedButton, clickCount: 1)
            try postMouse(
                type: mouseDownType(event.resolvedButton),
                point: point,
                button: event.resolvedButton,
                clickCount: event.resolvedClickCount
            )
            try postMouse(
                type: mouseUpType(event.resolvedButton),
                point: point,
                button: event.resolvedButton,
                clickCount: event.resolvedClickCount
            )
            noteButtonUp(event.resolvedButton)
        case .scroll:
            try postScroll(point: point, deltaX: event.deltaX ?? 0, deltaY: event.deltaY ?? 0)
        }
    }

    public func injectKey(_ event: ScreenKey) throws {
        guard hasPermission() else { throw InputInjectionError.permissionDenied }
        guard event.isValid else { throw InputInjectionError.invalidEvent }
        if let text = event.text, !text.isEmpty, event.key == nil {
            try postUnicode(text, action: event.action)
            return
        }
        guard let key = event.key else { throw InputInjectionError.invalidEvent }
        try postKey(key, action: event.action, modifiers: event.modifiers ?? [])
        if let text = event.text, !text.isEmpty, event.action == .press {
            try postUnicode(text, action: .press)
        }
    }

    public func releaseHeldButtons() {
        lock.lock()
        let buttons = pressedButtons
        let point = lastPoint
        pressedButtons.removeAll()
        lock.unlock()
        guard hasPermission() else { return }
        for button in buttons.reversed() {
            try? postMouse(
                type: mouseUpType(button),
                point: point,
                button: button,
                clickCount: 1
            )
        }
    }

    private func postMouse(
        type: CGEventType,
        point: CGPoint,
        button: ScreenPointerButton,
        clickCount: Int
    ) throws {
        guard let event = CGEvent(
            mouseEventSource: nil,
            mouseType: type,
            mouseCursorPosition: point,
            mouseButton: cgButton(button)
        ) else {
            throw InputInjectionError.injectionFailed
        }
        event.setIntegerValueField(.mouseEventClickState, value: Int64(clickCount))
        event.post(tap: .cghidEventTap)
    }

    private func postScroll(point: CGPoint, deltaX: Double, deltaY: Double) throws {
        try postMouse(type: .mouseMoved, point: point, button: .left, clickCount: 1)
        guard let event = CGEvent(
            scrollWheelEvent2Source: nil,
            units: .line,
            wheelCount: 2,
            wheel1: Int32(deltaY.rounded()),
            wheel2: Int32(deltaX.rounded()),
            wheel3: 0
        ) else {
            throw InputInjectionError.injectionFailed
        }
        event.location = point
        event.post(tap: .cghidEventTap)
    }

    private func postKey(_ key: String, action: ScreenKeyAction, modifiers: [ScreenKeyModifier]) throws {
        if let code = ScreenKeyMapping.virtualKeyCode(for: key) {
            let flags = cgFlags(modifiers)
            switch action {
            case .down:
                try postVirtualKey(code, keyDown: true, flags: flags)
            case .up:
                try postVirtualKey(code, keyDown: false, flags: flags)
            case .press:
                try postVirtualKey(code, keyDown: true, flags: flags)
                try postVirtualKey(code, keyDown: false, flags: flags)
            }
            return
        }
        if ScreenKeyMapping.isPrintableCharacter(key) {
            if ScreenKeyMapping.usesAnsiShortcut(modifiers: modifiers),
               let code = ScreenKeyMapping.ansiVirtualKeyCode(for: key) {
                var flags = cgFlags(modifiers)
                if key.count == 1, key != key.lowercased() {
                    flags.insert(.maskShift)
                }
                switch action {
                case .down:
                    try postVirtualKey(code, keyDown: true, flags: flags)
                case .up:
                    try postVirtualKey(code, keyDown: false, flags: flags)
                case .press:
                    try postVirtualKey(code, keyDown: true, flags: flags)
                    try postVirtualKey(code, keyDown: false, flags: flags)
                }
                return
            }
            try postUnicode(key, action: action)
            return
        }
        throw InputInjectionError.invalidEvent
    }

    private func postVirtualKey(_ code: UInt16, keyDown: Bool, flags: CGEventFlags) throws {
        guard let event = CGEvent(keyboardEventSource: nil, virtualKey: CGKeyCode(code), keyDown: keyDown) else {
            throw InputInjectionError.injectionFailed
        }
        event.flags = flags
        event.post(tap: .cghidEventTap)
    }

    private func postUnicode(_ text: String, action: ScreenKeyAction) throws {
        // Unicode events use virtual key 0 (`a`). Applying Command/Control/Option
        // would turn typed text into shortcuts, so modifiers stay clear here.
        let flags: CGEventFlags = []
        for slice in ScreenUnicodeChunks.utf16Slices(of: text) {
            var utf16 = slice
            switch action {
            case .down:
                try postUnicodeEvent(utf16: &utf16, keyDown: true, flags: flags)
            case .up:
                try postUnicodeEvent(utf16: &utf16, keyDown: false, flags: flags)
            case .press:
                try postUnicodeEvent(utf16: &utf16, keyDown: true, flags: flags)
                try postUnicodeEvent(utf16: &utf16, keyDown: false, flags: flags)
            }
        }
    }

    private func postUnicodeEvent(utf16: inout [UniChar], keyDown: Bool, flags: CGEventFlags) throws {
        guard let event = CGEvent(keyboardEventSource: nil, virtualKey: 0, keyDown: keyDown) else {
            throw InputInjectionError.injectionFailed
        }
        event.flags = flags
        event.keyboardSetUnicodeString(stringLength: utf16.count, unicodeString: &utf16)
        event.post(tap: .cghidEventTap)
    }

    private func mouseDownType(_ button: ScreenPointerButton) -> CGEventType {
        switch button {
        case .left: return .leftMouseDown
        case .right: return .rightMouseDown
        case .middle: return .otherMouseDown
        }
    }

    private func mouseUpType(_ button: ScreenPointerButton) -> CGEventType {
        switch button {
        case .left: return .leftMouseUp
        case .right: return .rightMouseUp
        case .middle: return .otherMouseUp
        }
    }

    private func mouseDraggedType(_ button: ScreenPointerButton) -> CGEventType {
        switch button {
        case .left: return .leftMouseDragged
        case .right: return .rightMouseDragged
        case .middle: return .otherMouseDragged
        }
    }

    private func cgButton(_ button: ScreenPointerButton) -> CGMouseButton {
        switch button {
        case .left: return .left
        case .right: return .right
        case .middle: return .center
        }
    }

    private func cgFlags(_ modifiers: [ScreenKeyModifier]) -> CGEventFlags {
        var flags: CGEventFlags = []
        for modifier in modifiers {
            switch modifier {
            case .shift: flags.insert(.maskShift)
            case .control: flags.insert(.maskControl)
            case .option: flags.insert(.maskAlternate)
            case .command: flags.insert(.maskCommand)
            }
        }
        return flags
    }

    private func remember(point: CGPoint) {
        lock.lock()
        lastPoint = point
        lock.unlock()
    }

    private func noteButtonDown(_ button: ScreenPointerButton) {
        lock.lock()
        pressedButtons.removeAll { $0 == button }
        pressedButtons.append(button)
        lock.unlock()
    }

    private func noteButtonUp(_ button: ScreenPointerButton) {
        lock.lock()
        pressedButtons.removeAll { $0 == button }
        lock.unlock()
    }

    private func currentPressedButton() -> ScreenPointerButton? {
        lock.lock()
        defer { lock.unlock() }
        return pressedButtons.last
    }
}

public enum ScreenControlSettings {
    public static let privacyURL = URL(
        string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility"
    )!

    @MainActor
    public static func openSystemSettings() {
        NSWorkspace.shared.open(privacyURL)
    }
}
