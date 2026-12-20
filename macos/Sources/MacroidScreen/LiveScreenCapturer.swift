import AppKit
import CoreGraphics
import CoreVideo
import Foundation
import ScreenCaptureKit

/// Captures the main display with ScreenCaptureKit. Requires Screen Recording permission.
public struct LiveScreenCapturer: ScreenCapturing {
    public init() {}

    public func hasPermission() -> Bool {
        CGPreflightScreenCaptureAccess()
    }

    public func requestPermission() -> Bool {
        if CGPreflightScreenCaptureAccess() {
            return true
        }
        return CGRequestScreenCaptureAccess()
    }

    public func captureJPEG(maxWidth: Int, maxHeight: Int, quality: Int) async throws -> CapturedScreenFrame {
        guard hasPermission() else {
            throw ScreenCaptureError.permissionDenied
        }
        let content = try await SCShareableContent.current
        guard let display = content.displays.first else {
            throw ScreenCaptureError.noDisplay
        }
        let scaled = ScreenFrameEncoder.scaledSize(
            width: display.width,
            height: display.height,
            maxWidth: maxWidth,
            maxHeight: maxHeight
        )
        let filter = SCContentFilter(display: display, excludingWindows: [])
        let configuration = SCStreamConfiguration()
        configuration.width = scaled.0
        configuration.height = scaled.1
        configuration.showsCursor = true
        configuration.pixelFormat = kCVPixelFormatType_32BGRA
        let image = try await SCScreenshotManager.captureImage(
            contentFilter: filter,
            configuration: configuration
        )
        let jpeg = try ScreenFrameEncoder.jpeg(from: image, quality: quality)
        return CapturedScreenFrame(jpeg: jpeg, width: image.width, height: image.height)
    }
}

public enum ScreenCaptureSettings {
    public static let privacyURL = URL(
        string: "x-apple.systempreferences:com.apple.preference.security?Privacy_ScreenCapture"
    )!

    @MainActor
    public static func openSystemSettings() {
        NSWorkspace.shared.open(privacyURL)
    }
}
