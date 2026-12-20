import Foundation
import MacroidProtocol

public struct CapturedScreenFrame: Sendable, Equatable {
    public var jpeg: Data
    public var width: Int
    public var height: Int

    public init(jpeg: Data, width: Int, height: Int) {
        self.jpeg = jpeg
        self.width = width
        self.height = height
    }
}

public enum ScreenCaptureError: Error, Equatable, Sendable {
    case permissionDenied
    case noDisplay
    case encodeFailed
}

/// Host-side capture used by the paired screen stream. Tests inject a fake.
public protocol ScreenCapturing: Sendable {
    func hasPermission() -> Bool
    func requestPermission() -> Bool
    func beginCapture()
    func endCapture()
    func captureJPEG(maxWidth: Int, maxHeight: Int, quality: Int) async throws -> CapturedScreenFrame
}

extension ScreenCapturing {
    public func beginCapture() {}
    public func endCapture() {}
}

public enum ScreenCapturePermissionCopy: Sendable {
    public static let disabled =
        "Screen view is off. Turn on Allow screen view before a paired phone can see this Mac."
    public static let missing =
        "Screen Recording is off. Grant it in System Settings → Privacy & Security → Screen Recording so the paired phone can view this Mac."
    public static let granted = "Screen Recording is granted. The paired phone can view this Mac."
    public static let streaming = "The paired phone is viewing this Mac screen."
}
