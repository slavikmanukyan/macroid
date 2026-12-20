import AppKit
import CoreGraphics
import CoreVideo
import Foundation
import ScreenCaptureKit

/// Captures the main display with ScreenCaptureKit. Requires Screen Recording permission.
public final class LiveScreenCapturer: ScreenCapturing, @unchecked Sendable {
    private let lock = NSLock()
    private var cachedDisplay: SCDisplay?
    private var cachedFilter: SCContentFilter?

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

    public func beginCapture() {
        clearCache()
    }

    public func endCapture() {
        clearCache()
    }

    public func captureJPEG(maxWidth: Int, maxHeight: Int, quality: Int) async throws -> CapturedScreenFrame {
        guard hasPermission() else {
            throw ScreenCaptureError.permissionDenied
        }
        let display = try await mainDisplay()
        let scaled = ScreenFrameEncoder.scaledSize(
            width: display.width,
            height: display.height,
            maxWidth: maxWidth,
            maxHeight: maxHeight
        )
        let filter = contentFilter(for: display)
        let configuration = SCStreamConfiguration()
        configuration.width = scaled.0
        configuration.height = scaled.1
        configuration.showsCursor = true
        configuration.pixelFormat = kCVPixelFormatType_32BGRA
        let image = try await SCScreenshotManager.captureImage(
            contentFilter: filter,
            configuration: configuration
        )
        let encoded = try ScreenFrameEncoder.jpeg(from: image, quality: quality)
        return CapturedScreenFrame(jpeg: encoded.data, width: encoded.width, height: encoded.height)
    }

    private func mainDisplay() async throws -> SCDisplay {
        let mainID = CGMainDisplayID()
        lock.lock()
        if let cachedDisplay, cachedDisplay.displayID == mainID {
            let display = cachedDisplay
            lock.unlock()
            return display
        }
        lock.unlock()

        let content = try await SCShareableContent.current
        guard let display = content.displays.first(where: { $0.displayID == mainID }) ?? content.displays.first else {
            throw ScreenCaptureError.noDisplay
        }
        lock.lock()
        cachedDisplay = display
        cachedFilter = SCContentFilter(display: display, excludingWindows: [])
        lock.unlock()
        return display
    }

    private func contentFilter(for display: SCDisplay) -> SCContentFilter {
        lock.lock()
        if let cachedFilter, cachedDisplay?.displayID == display.displayID {
            let filter = cachedFilter
            lock.unlock()
            return filter
        }
        lock.unlock()
        let filter = SCContentFilter(display: display, excludingWindows: [])
        lock.lock()
        cachedDisplay = display
        cachedFilter = filter
        lock.unlock()
        return filter
    }

    private func clearCache() {
        lock.lock()
        cachedDisplay = nil
        cachedFilter = nil
        lock.unlock()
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
