import Foundation

#if os(macOS)
import AppKit
#endif

/// Minimal pasteboard surface so the clipboard engine can run against a fake
/// in unit tests without touching `NSPasteboard.general`.
public protocol PasteboardAccessing: AnyObject, Sendable {
    var changeCount: Int { get }
    /// UTI / pasteboard type identifiers currently advertised.
    var typeIdentifiers: [String] { get }
    func string(forType type: String) -> String?
    func data(forType type: String) -> Data?
    @discardableResult
    func clearContents() -> Int
    @discardableResult
    func setString(_ string: String, forType type: String) -> Bool
    @discardableResult
    func setData(_ data: Data, forType type: String) -> Bool
}

/// Pasteboard type identifiers used by Macroid.
public enum PasteboardTypes: Sendable {
    public static let utf8PlainText = "public.utf8-plain-text"
    public static let png = "public.png"
    public static let jpeg = "public.jpeg"
    public static let tiff = "public.tiff"
    public static let html = "public.html"
    public static let rtf = "public.rtf"
}

#if os(macOS)
/// `NSPasteboard` adapter used by the production watcher/writer.
public final class SystemPasteboard: PasteboardAccessing, @unchecked Sendable {
    private let pasteboard: NSPasteboard

    public init(_ pasteboard: NSPasteboard) {
        self.pasteboard = pasteboard
    }

    public static var general: SystemPasteboard {
        SystemPasteboard(.general)
    }

    public var changeCount: Int { pasteboard.changeCount }

    public var typeIdentifiers: [String] {
        (pasteboard.types ?? []).map(\.rawValue)
    }

    public func string(forType type: String) -> String? {
        pasteboard.string(forType: NSPasteboard.PasteboardType(type))
            ?? (type == PasteboardTypes.utf8PlainText
                ? pasteboard.string(forType: .string)
                : nil)
    }

    public func data(forType type: String) -> Data? {
        pasteboard.data(forType: NSPasteboard.PasteboardType(type))
    }

    @discardableResult
    public func clearContents() -> Int {
        pasteboard.clearContents()
    }

    @discardableResult
    public func setString(_ string: String, forType type: String) -> Bool {
        pasteboard.setString(string, forType: NSPasteboard.PasteboardType(type))
    }

    @discardableResult
    public func setData(_ data: Data, forType type: String) -> Bool {
        pasteboard.setData(data, forType: NSPasteboard.PasteboardType(type))
    }
}
#endif

/// Best-effort origin-app lookup. macOS does not stamp a reliable source
/// bundle ID on every pasteboard write; the frontmost app is the usual heuristic.
public protocol OriginAppProviding: Sendable {
    func currentOriginApp() -> String?
}

/// Always returns `nil`. Useful in tests that do not care about origin.
public struct UnknownOriginAppProvider: OriginAppProviding {
    public init() {}
    public func currentOriginApp() -> String? { nil }
}

#if os(macOS)
public struct FrontmostAppOriginProvider: OriginAppProviding {
    public init() {}

    public func currentOriginApp() -> String? {
        NSWorkspace.shared.frontmostApplication?.bundleIdentifier
    }
}
#endif
