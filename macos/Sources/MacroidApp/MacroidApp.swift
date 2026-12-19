import AppKit
import MacroidClipboard
import MacroidDiscovery
import SwiftUI

/// Menu bar entry point. Pairing and Settings live in dedicated windows.
@main
struct MacroidApp: App {
    @NSApplicationDelegateAdaptor(MacroidAppDelegate.self) private var appDelegate
    @State private var model: AppModel

    init() {
        let clipboard: any ClipboardSyncing = PasteboardController()
        let discovery: any TailscaleDiscovering = TailscaleCLIDiscovery()
        _model = State(
            initialValue: AppModel(
                discovery: discovery,
                clipboard: clipboard,
                pairing: nil,
                server: nil,
                tokenStore: KeychainTokenStore(),
                metadataStore: UserDefaultsPeerMetadataStore(),
                settingsStore: UserDefaultsSettingsStore(),
                launchAtLogin: SMAppLaunchAtLoginController(),
                pasteboardReader: SystemPasteboardReader()
            )
        )
    }

    var body: some Scene {
        MenuBarExtra {
            MenuBarView()
                .environment(model)
        } label: {
            Label("Macroid", systemImage: model.status.menuBarSymbol)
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
        .defaultSize(width: 420, height: 560)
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
