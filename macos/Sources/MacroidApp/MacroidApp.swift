import AppKit
import SwiftUI
import MacroidClipboard
import MacroidDiscovery
import MacroidProtocol
import MacroidTransport

/// Menu bar entry point. UI, pairing sheet, and status belong to the app agent.
@main
struct MacroidApp: App {
    @StateObject private var session = AppSession()

    var body: some Scene {
        MenuBarExtra("Macroid", systemImage: "rectangle.on.rectangle") {
            ContentView()
                .environmentObject(session)
        }
        .menuBarExtraStyle(.window)
    }
}

@MainActor
final class AppSession: ObservableObject {
    @Published var paired: Bool = false
    @Published var lastClipboardHash: String?
    @Published var statusLine: String = "Not paired"

    let deviceId = LowercaseUUID()
    /// Example CGNAT bind target (generic, not a real node).
    let exampleEndpoint = PeerEndpoint(host: "100.64.0.10")
    var discovery: any TailscaleDiscovering = TailscaleCLIDiscovery()
    #if os(macOS)
    var clipboard: (any ClipboardSyncing)?
    #endif
}

struct ContentView: View {
    @EnvironmentObject private var session: AppSession

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            Text("Macroid")
                .font(.headline)
            Text(session.statusLine)
                .font(.subheadline)
                .foregroundStyle(.secondary)
            Text("Clipboard sync over Tailscale. Pair a phone to get started.")
                .font(.caption)
                .foregroundStyle(.secondary)
            Button("Generate pairing code") {
                session.statusLine = "Pairing UI is owned by the app module."
            }
            Divider()
            Button("Quit Macroid") {
                NSApplication.shared.terminate(nil)
            }
        }
        .padding()
        .frame(width: 280)
    }
}
