import AppKit
import Foundation
import MacroidActions
import MacroidClipboard
import MacroidDiscovery
import MacroidScreen
import MacroidTerminal
import MacroidTransport
import SwiftUI

/// Menu bar entry point. Pairing and Settings live in dedicated windows.
@main
struct MacroidApp: App {
    @NSApplicationDelegateAdaptor(MacroidAppDelegate.self) private var appDelegate
    @State private var model: AppModel

    init() {
        let settingsStore = UserDefaultsSettingsStore()
        let deviceId = settingsStore.loadDeviceId()
        let deviceName = Host.current().localizedName ?? "Mac"
        let clipboard: any ClipboardSyncing = PasteboardController(
            localDeviceId: deviceId.description
        )
        let discovery: any TailscaleDiscovering = TailscaleCLIDiscovery()
        let hostTokens = MacroidTransport.KeychainTokenStore()
        let presenters = Self.makeNotificationPresenters()
        let model = AppModel(
            discovery: discovery,
            clipboard: clipboard,
            pairing: nil,
            server: nil,
            tokenStore: HostOwnedTokenStore(),
            metadataStore: UserDefaultsPeerMetadataStore(),
            settingsStore: settingsStore,
            launchAtLogin: SMAppLaunchAtLoginController(),
            pasteboardReader: SystemPasteboardReader(),
            hostBuilder: LiveHostBuilder(tokenStore: hostTokens),
            hostTokenStore: hostTokens,
            notificationPresenter: presenters.mirrored,
            fileDropNotificationPresenter: presenters.fileDrop,
            actionExecutor: NativeActionExecutor(),
            screenCapturer: LiveScreenCapturer(),
            shellRunner: LiveShellRunner(),
            deviceName: deviceName
        )
        MacroidAppDelegate.model = model
        _model = State(initialValue: model)
    }

    /// `UNUserNotificationCenter.current()` throws outside a `.app` bundle
    /// (`swift run MacroidApp`). Fall back to no-op presenters in that case.
    /// The live presenter is stored as both protocol types so file-drop banners
    /// cannot silently fall back to the no-op after an existential cast.
    private static func makeNotificationPresenters() -> (
        mirrored: any MirroredNotificationPresenting,
        fileDrop: any FileDropNotificationPresenting
    ) {
        let bundle = Bundle.main
        if bundle.bundleURL.pathExtension == "app", bundle.bundleIdentifier != nil {
            let presenter = UserNotificationCenterPresenter()
            return (presenter, presenter)
        }
        return (NoOpMirroredNotificationPresenter(), NoOpFileDropNotificationPresenter())
    }

    var body: some Scene {
        MenuBarExtra {
            MenuBarView()
                .environment(model)
        } label: {
            Label("Macroid", systemImage: model.menuBarSymbol)
                .background(LaunchWindowOpener())
                .task {
                    await model.start()
                }
        }
        .menuBarExtraStyle(.window)

        Settings {
            SettingsView()
                .environment(model)
        }

        Window("Pair a Device", id: AppWindowID.pairing) {
            PairingView()
                .environment(model)
        }
        .windowResizability(.contentSize)
        .defaultSize(width: 420, height: 620)

        Window("Phone Files", id: AppWindowID.files) {
            FileExplorerView()
                .environment(model)
        }
        .defaultSize(width: 560, height: 460)

        Window("Macroid", id: AppWindowID.main) {
            MenuBarView()
                .environment(model)
        }
        .windowResizability(.contentSize)
        .defaultSize(width: 368, height: 520)
    }
}

enum AppWindowID {
    static let pairing = "pairing"
    static let files = "files"
    static let main = "main"
}

extension Notification.Name {
    static let macroidShowUI = Notification.Name("dev.macroid.showUI")
}

/// Opens the Macroid window when Applications, Spotlight, or Finder launches the app.
private struct LaunchWindowOpener: View {
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        Color.clear
            .frame(width: 0, height: 0)
            .onAppear {
                MacroidAppDelegate.showMainWindow(using: openWindow)
            }
            .onReceive(NotificationCenter.default.publisher(for: .macroidShowUI)) { _ in
                MacroidAppDelegate.showMainWindow(using: openWindow)
            }
    }
}

/// Accessory policy keeps Macroid in the menu bar without a Dock icon.
final class MacroidAppDelegate: NSObject, NSApplicationDelegate {
    /// Set from `MacroidApp.init` so launch can start the Tailscale host even
    /// when the MenuBarExtra window has not been opened yet.
    static var model: AppModel?

    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.accessory)
        NSApp.servicesProvider = SendToPhoneService.shared
        NSUpdateDynamicServices()
        Task { @MainActor in
            await Self.model?.start()
        }
        Self.requestMainWindow()
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        Self.requestMainWindow()
        Task { @MainActor in
            await Self.model?.start()
        }
        return true
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        false
    }

    static func requestMainWindow() {
        NSApp.activate(ignoringOtherApps: true)
        NotificationCenter.default.post(name: .macroidShowUI, object: nil)
        bringExistingWindowsForward()
    }

    static func showMainWindow(using openWindow: OpenWindowAction) {
        NSApp.activate(ignoringOtherApps: true)
        openWindow(id: AppWindowID.main)
        bringExistingWindowsForward()
    }

    private static func bringExistingWindowsForward() {
        for window in NSApp.windows where window.frame.height > 40 && !window.styleMask.contains(.nonactivatingPanel) {
            window.makeKeyAndOrderFront(nil)
            window.orderFrontRegardless()
        }
    }
}
