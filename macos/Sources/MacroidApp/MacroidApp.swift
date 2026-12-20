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
        let notifications = Self.makeNotificationPresenter()
        _model = State(
            initialValue: AppModel(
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
                notificationPresenter: notifications,
                fileDropNotificationPresenter: notifications as? any FileDropNotificationPresenting,
                actionExecutor: NativeActionExecutor(),
                screenCapturer: LiveScreenCapturer(),
                shellRunner: LiveShellRunner(),
                deviceName: deviceName
            )
        )
    }

    /// `UNUserNotificationCenter.current()` throws outside a `.app` bundle
    /// (`swift run MacroidApp`). Fall back to a no-op presenter in that case.
    private static func makeNotificationPresenter() -> any MirroredNotificationPresenting {
        let bundle = Bundle.main
        if bundle.bundleURL.pathExtension == "app", bundle.bundleIdentifier != nil {
            return UserNotificationCenterPresenter()
        }
        return NoOpMirroredNotificationPresenter()
    }

    var body: some Scene {
        MenuBarExtra {
            MenuBarView()
                .environment(model)
        } label: {
            Label("Macroid", systemImage: model.menuBarSymbol)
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
    }
}

enum AppWindowID {
    static let pairing = "pairing"
}

/// Accessory policy keeps Macroid in the menu bar without a Dock icon.
final class MacroidAppDelegate: NSObject, NSApplicationDelegate {
    func applicationDidFinishLaunching(_ notification: Notification) {
        NSApp.setActivationPolicy(.accessory)
    }

    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool {
        false
    }
}
