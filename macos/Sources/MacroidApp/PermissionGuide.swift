import AppKit
import SwiftUI
import MacroidControl
import MacroidScreen

enum GuidedPermission: CaseIterable {
    case accessibility, screenRecording, notifications

    var title: String {
        switch self {
        case .accessibility: "Accessibility"
        case .screenRecording: "Screen Recording"
        case .notifications: "Notifications"
        }
    }

    var settingsURL: URL {
        switch self {
        case .accessibility: ScreenControlSettings.privacyURL
        case .screenRecording: ScreenCaptureSettings.privacyURL
        case .notifications: URL(string: "x-apple.systempreferences:com.apple.Notifications-Settings.extension?id=dev.macroid")!
        }
    }

    func dragURL(for url: URL) -> URL? {
        guard self != .notifications, url.isFileURL, url.pathExtension == "app",
              !url.path.hasPrefix("/Volumes/"), !url.pathComponents.contains("AppTranslocation")
        else { return nil }
        return url
    }
}

struct GuidePlacement: Equatable {
    let frame: CGRect
    let arrow: String

    static func beside(_ window: CGRect, in screen: CGRect, size: CGSize) -> Self {
        let safe = screen.insetBy(dx: 12, dy: 12)
        let w = size.width, h = size.height
        let x = min(max(window.midX - w/2, safe.minX), safe.maxX - w)
        let y = min(max(window.midY - h/2, safe.minY), safe.maxY - h)
        let positions: [(CGFloat, CGFloat, String)] = [
            (window.maxX + 12, y, "arrow.left"),
            (window.minX - w - 12, y, "arrow.right"),
            (x, window.minY - h - 12, "arrow.up"),
            (x, window.maxY + 12, "arrow.down")
        ]
        for (left, bottom, arrow) in positions {
            let frame = CGRect(x: left, y: bottom, width: w, height: h)
            if safe.contains(frame) { return Self(frame: frame, arrow: arrow) }
        }
        // On a small display stay over the sidebar, away from the permission switches.
        return Self(frame: CGRect(x: safe.minX, y: safe.minY, width: w, height: h), arrow: "arrow.up.right")
    }
}

/// Lives only for an explicit local request. Window metadata is used for positioning,
/// never to read Settings controls or infer whether the user granted permission.
@MainActor
final class PermissionGuide {
    private var panel: NSPanel?
    private var task: Task<Void, Never>?

    func dismiss() {
        task?.cancel()
        task = nil
        panel?.orderOut(nil)
        panel = nil
    }

    func open(_ permission: GuidedPermission, check: @escaping @MainActor () async -> Bool) {
        dismiss()
        guard NSWorkspace.shared.open(permission.settingsURL) else { return }
        let state = GuideState()
        let view = PermissionGuideView(permission: permission, state: state, bundle: Bundle.main.bundleURL) {
            [weak self] in self?.dismiss()
        }
        let host = NSHostingView(rootView: view)
        let window = NSPanel(contentRect: CGRect(origin: .zero, size: host.fittingSize),
                             styleMask: [.borderless, .nonactivatingPanel], backing: .buffered, defer: false)
        window.isOpaque = false
        window.backgroundColor = .clear
        window.hasShadow = true
        window.isReleasedWhenClosed = false
        window.level = .floating
        window.hidesOnDeactivate = false
        window.becomesKeyOnlyIfNeeded = true
        window.collectionBehavior = [.moveToActiveSpace, .fullScreenAuxiliary, .transient]
        window.contentView = host
        panel = window
        task = Task { [weak self, weak window] in
            defer { if !Task.isCancelled { self?.dismiss() } }
            // Track movement at 4 Hz, check authorization once a second. Stop after
            // two minutes, or ten seconds away from Settings (allowing for auth dialogs).
            var absent = 0
            for tick in 0..<480 {
                guard !Task.isCancelled, let window else { return }
                let placement = Self.settingsPlacement(size: window.frame.size)
                if let placement {
                    absent = 0
                    if state.arrow != placement.arrow { state.arrow = placement.arrow }
                    if window.frame.origin != placement.frame.origin {
                        window.setFrameOrigin(placement.frame.origin)
                    }
                    if !window.isVisible { window.orderFrontRegardless() }
                } else {
                    if window.isVisible { window.orderOut(nil) }
                    absent += 1
                }
                if tick.isMultiple(of: 4), await check() {
                    guard !Task.isCancelled else { return }
                    if window.isVisible {
                        state.granted = true
                        try? await Task.sleep(for: .seconds(1.2))
                    }
                    return
                }
                if absent >= 40 { return }
                try? await Task.sleep(for: .milliseconds(250))
            }
        }
    }

    private static func settingsPlacement(size: CGSize) -> GuidePlacement? {
        guard let app = NSWorkspace.shared.frontmostApplication,
              app.bundleIdentifier == "com.apple.systempreferences",
              let top = NSScreen.screens.first?.frame.maxY,
              let windows = CGWindowListCopyWindowInfo([.optionOnScreenOnly, .excludeDesktopElements],
                                                       kCGNullWindowID) as? [[String: Any]] else { return nil }
        for info in windows {
            guard info[kCGWindowOwnerPID as String] as? pid_t == app.processIdentifier,
                  info[kCGWindowLayer as String] as? Int == 0,
                  let bounds = info[kCGWindowBounds as String] as? NSDictionary,
                  let rect = CGRect(dictionaryRepresentation: bounds),
                  rect.width > 420, rect.height > 300 else { continue }
            let frame = CGRect(x: rect.minX, y: top - rect.maxY, width: rect.width, height: rect.height)
            let screen = NSScreen.screens.max {
                $0.frame.intersection(frame).area < $1.frame.intersection(frame).area
            }
            guard let screen, screen.frame.intersects(frame) else { return nil }
            return .beside(frame, in: screen.visibleFrame, size: size)
        }
        return nil
    }
}

private extension CGRect {
    var area: CGFloat { isNull ? 0 : width * height }
}

@Observable
final class GuideState {
    var arrow = "arrow.left"
    var granted = false
}
