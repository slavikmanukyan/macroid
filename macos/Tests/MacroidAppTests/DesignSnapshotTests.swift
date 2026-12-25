import AppKit
import SwiftUI
import XCTest
@testable import MacroidApp
import MacroidDiscovery
import MacroidProtocol
import MacroidTransport

/// Renders the main views offscreen with fake data for design review.
/// Skipped unless `MACROID_SNAPSHOT_DIR` is set:
/// `MACROID_SNAPSHOT_DIR=/tmp/shots swift test --filter DesignSnapshotTests`
@MainActor
final class DesignSnapshotTests: XCTestCase {
    private let phoneId = LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!
    private var appearance = NSAppearance(named: .darkAqua)!

    func testRenderDesignSheet() async throws {
        let environment = ProcessInfo.processInfo.environment
        guard let path = environment["MACROID_SNAPSHOT_DIR"] else {
            throw XCTSkip("Set MACROID_SNAPSHOT_DIR to render design snapshots.")
        }
        if environment["MACROID_SNAPSHOT_APPEARANCE"] == "light" {
            appearance = NSAppearance(named: .aqua)!
        }
        _ = NSApplication.shared
        NSApp.appearance = appearance
        let directory = URL(fileURLWithPath: path, isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)

        // Fixed file activity, so other tests' history never shows up.
        let key = FileTransferHistory.defaultsKey
        let saved = UserDefaults.standard.data(forKey: key)
        defer { UserDefaults.standard.set(saved, forKey: key) }
        var files = FileTransferHistory()
        files.record(filename: "invoice-march.pdf", kind: .declined, at: Date(timeIntervalSinceNow: -5400))
        files.record(filename: "IMG_2041.jpg", kind: .received, at: Date(timeIntervalSinceNow: -900))
        files.record(filename: "design-notes.md", kind: .delivered, at: Date(timeIntervalSinceNow: -120))
        files.save()

        let connected = try await makeModel(connected: true)
        let attention = try await makeModel(connected: false, discovery: FailingDiscovery(), controlGranted: false)
        let fresh = try await makeModel(connected: false, paired: false)

        var shots: [(String, NSImage)] = []
        shots.append(("popup-connected", await render(MenuBarView().environment(connected), width: 368, height: 560, fullContent: true)))
        shots.append(("popup-attention", await render(MenuBarView().environment(attention), width: 368, height: 560, fullContent: true)))
        shots.append(("popup-onboarding", await render(MenuBarView().environment(fresh), width: 368, height: 560, fullContent: true)))
        for pane in [SettingsPane.general, .screen, .devices] {
            let view = SettingsView(initialPane: pane).environment(connected)
            shots.append(("settings-\(pane.rawValue)", await render(view, width: 720, height: 540, fullContent: false)))
        }

        // Not part of the sheet: the popup's second activity tab.
        let filesTab = await render(MenuBarView(initialActivity: .files).environment(connected), width: 368, height: 560, fullContent: true)
        try write(filesTab, to: directory.appendingPathComponent("extra-files.png"))

        // Also outside the sheet: a live incoming file and the other windows.
        let incoming = try await makeModel(connected: true)
        try await offerFile(named: "quarterly-report.pdf", to: incoming)
        let extras: [(String, NSImage)] = [
            ("extra-incoming", await render(MenuBarView().environment(incoming), width: 368, height: 560, fullContent: true)),
            ("extra-pairing", await render(PairingView().environment(fresh), width: 440, height: 640, fullContent: false)),
            ("extra-phone-files", await render(FileExplorerView().environment(connected), width: 560, height: 460, fullContent: false))
        ]
        for (name, image) in extras {
            try write(image, to: directory.appendingPathComponent("\(name).png"))
        }

        for (name, image) in shots {
            try write(image, to: directory.appendingPathComponent("\(name).png"))
        }
        try write(sheet(shots), to: directory.appendingPathComponent("sheet.png"))
    }

    func testPermissionGuide() async throws {
        let env = ProcessInfo.processInfo.environment
        guard let path = env["MACROID_SNAPSHOT_DIR"] else {
            throw XCTSkip("Set MACROID_SNAPSHOT_DIR to render permission guidance.")
        }
        let directory = URL(fileURLWithPath: path, isDirectory: true)
        try FileManager.default.createDirectory(at: directory, withIntermediateDirectories: true)
        _ = NSApplication.shared
        let bundle = URL(fileURLWithPath: env["MACROID_SAMPLE_APP"] ?? "/Applications/Macroid.app")
        for style in [NSAppearance.Name.aqua, .darkAqua] {
            appearance = NSAppearance(named: style)!
            for permission in GuidedPermission.allCases {
                let guide = PermissionGuideView(permission: permission, state: GuideState(), bundle: bundle) {}
                let height = NSHostingView(rootView: guide).fittingSize.height
                let image = await render(guide, width: 314, height: height, fullContent: false)
                try write(image, to: directory.appendingPathComponent("\(style.rawValue)-\(permission).png"))
            }
        }
    }

    private func offerFile(named name: String, to model: AppModel) async throws {
        let root = FileManager.default.temporaryDirectory
            .appendingPathComponent("macroid-design-\(UUID().uuidString)", isDirectory: true)
        try FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        defer { try? FileManager.default.removeItem(at: root) }
        let source = root.appendingPathComponent(name)
        try Data(repeating: 0x20, count: 248_000).write(to: source)
        let sender = FileDropEngine(storage: DirectoryFileDropStorage(downloadsDirectory: root, temporaryDirectory: root))
        let offer = try sender.beginSend(fileURL: source, mimeType: "application/pdf")
        await model.dispatchFileDrop(AnyEnvelope(
            type: .fileDropOffer,
            sourceDeviceId: phoneId,
            payload: try EnvelopePayload.encode(offer)
        ))
    }

    private func makeModel(
        connected: Bool,
        paired: Bool = true,
        discovery: any TailscaleDiscovering = OnlineDiscovery(),
        controlGranted: Bool = true
    ) async throws -> AppModel {
        let tokens = InMemoryTokenStore()
        let peers = InMemoryPeerMetadataStore()
        if paired {
            try tokens.save(token: DeviceToken("macroid_dGVzdC10b2tlbi1ub3QtYS1yZWFsLXNlY3JldA"), for: phoneId.description)
            peers.save([PairedPeer(
                id: phoneId.description,
                deviceName: "Pixel 9 Pro",
                magicDNS: "my-phone.tailnet.ts.net",
                pairedAt: Date()
            )])
        }
        var settings = AppSettings.default
        settings.allowedActions = ["lock_mac", "pause_media", "toggle_mute"]
        settings.allowScreenView = true
        settings.allowScreenControl = true
        let clipboard = MockClipboard()
        let model = AppModel(
            discovery: discovery,
            clipboard: clipboard,
            pairing: nil,
            server: nil,
            tokenStore: tokens,
            metadataStore: peers,
            settingsStore: InMemorySettingsStore(settings: settings),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: RecordingSender(),
            screenCapturer: FakeScreenCapturer(granted: true),
            shellRunner: FakeShellRunner(),
            inputInjector: FakeInputInjector(granted: controlGranted),
            deviceName: "Mac"
        )
        await model.start()
        if connected {
            await model.handleSessionEvent(.connected(deviceId: phoneId))
            for text in ["ssh build@100.64.0.10", "Meeting moved to 15:30, same room", "https://example.com/release-notes"] {
                clipboard.currentText = text
                await model.pushClipboardNow()
            }
        }
        return model
    }

    private func render<V: View>(
        _ view: V,
        width: CGFloat,
        height: CGFloat,
        fullContent: Bool
    ) async -> NSImage {
        let host = NSHostingView(rootView: view)
        host.frame = NSRect(x: 0, y: 0, width: width, height: height)
        let window = ActiveWindow(contentRect: host.frame, styleMask: [.borderless], backing: .buffered, defer: false)
        window.appearance = appearance
        window.contentView = host
        for _ in 0..<6 {
            host.layoutSubtreeIfNeeded()
            try? await Task.sleep(nanoseconds: 60_000_000)
        }
        let target: NSView = fullContent ? (scrollView(in: host)?.documentView ?? host) : host
        let size = target.bounds.size
        let rep = NSBitmapImageRep(
            bitmapDataPlanes: nil,
            pixelsWide: Int(size.width * 2), pixelsHigh: Int(size.height * 2),
            bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
            colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0
        )!
        rep.size = size
        target.cacheDisplay(in: target.bounds, to: rep)
        let image = NSImage(size: size)
        image.lockFocus()
        appearance.performAsCurrentDrawingAppearance {
            NSColor(MacroidTheme.background).setFill()
            NSRect(origin: .zero, size: size).fill()
        }
        rep.draw(in: NSRect(origin: .zero, size: size), from: .zero, operation: .sourceOver, fraction: 1, respectFlipped: false, hints: nil)
        image.unlockFocus()
        window.contentView = nil
        return image
    }

    private func scrollView(in view: NSView) -> NSScrollView? {
        if let scroll = view as? NSScrollView { return scroll }
        for child in view.subviews {
            if let found = scrollView(in: child) { return found }
        }
        return nil
    }

    /// Popups in the top row, settings panes in a column beside them.
    private func sheet(_ shots: [(String, NSImage)]) -> NSImage {
        let gap: CGFloat = 24
        let popups = shots.filter { $0.0.hasPrefix("popup") }.map(\.1)
        let panes = shots.filter { $0.0.hasPrefix("settings") }.map(\.1)
        let popupWidth = popups.reduce(gap) { $0 + $1.size.width + gap }
        let paneWidth = (panes.map(\.size.width).max() ?? 0) + gap
        let paneHeight = panes.reduce(gap) { $0 + $1.size.height + gap }
        let height = max(paneHeight, (popups.map(\.size.height).max() ?? 0) + gap * 2)
        let image = NSImage(size: NSSize(width: popupWidth + paneWidth, height: height))
        image.lockFocus()
        NSColor(white: 0.5, alpha: 1).setFill()
        NSRect(origin: .zero, size: image.size).fill()
        var x = gap
        for popup in popups {
            popup.draw(at: NSPoint(x: x, y: height - gap - popup.size.height), from: .zero, operation: .sourceOver, fraction: 1)
            x += popup.size.width + gap
        }
        var y = height - gap
        for pane in panes {
            y -= pane.size.height
            pane.draw(at: NSPoint(x: x, y: y), from: .zero, operation: .sourceOver, fraction: 1)
            y -= gap
        }
        image.unlockFocus()
        return image
    }

    private func write(_ image: NSImage, to url: URL) throws {
        let data = try XCTUnwrap(image.tiffRepresentation)
        let rep = try XCTUnwrap(NSBitmapImageRep(data: data))
        try XCTUnwrap(rep.representation(using: .png, properties: [:])).write(to: url)
    }
}

/// Controls draw in their active style only inside a key window.
private final class ActiveWindow: NSWindow {
    override var isKeyWindow: Bool { true }
    override var isMainWindow: Bool { true }
}
