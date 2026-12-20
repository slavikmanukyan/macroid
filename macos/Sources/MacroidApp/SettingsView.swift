import AppKit
import MacroidProtocol
import MacroidScreen
import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var peerPendingUnpair: PairedPeer?

    var body: some View {
        TabView {
            generalTab
                .tabItem { Label("General", systemImage: "gearshape") }
            clipboardTab
                .tabItem { Label("Clipboard", systemImage: "doc.on.clipboard") }
            notificationsTab
                .tabItem { Label("Notifications", systemImage: "bell") }
            quickActionsTab
                .tabItem { Label("Quick Actions", systemImage: "bolt") }
            screenTab
                .tabItem { Label("Screen", systemImage: "rectangle.on.rectangle") }
            devicesTab
                .tabItem { Label("Devices", systemImage: "laptopcomputer.and.iphone") }
            advancedTab
                .tabItem { Label("Advanced", systemImage: "slider.horizontal.3") }
        }
        .frame(minWidth: 520, minHeight: 460)
        .padding()
        .task {
            await model.start()
        }
        .onAppear {
            NSApp.activate(ignoringOtherApps: true)
        }
        .alert(
            "Unpair this device?",
            isPresented: Binding(
                get: { peerPendingUnpair != nil },
                set: { if !$0 { peerPendingUnpair = nil } }
            ),
            presenting: peerPendingUnpair
        ) { peer in
            Button("Unpair / Revoke", role: .destructive) {
                Task { await model.unpair(peer) }
            }
            Button("Cancel", role: .cancel) {}
        } message: { peer in
            Text("This revokes the pairing token for \(peer.deviceName). You will need to pair again to sync.")
        }
    }

    private var generalTab: some View {
        settingsForm {
            Section("Startup") {
                Toggle("Launch at login", isOn: Binding(
                    get: { model.launchAtLogin },
                    set: { model.setLaunchAtLogin($0) }
                ))
            }
        }
    }

    private var clipboardTab: some View {
        settingsForm {
            Section("Clipboard") {
                Toggle("Auto-sync clipboard", isOn: Binding(
                    get: { model.autoSync },
                    set: { model.setAutoSync($0) }
                ))
                Toggle("Sync images and rich text", isOn: Binding(
                    get: { model.syncMedia },
                    set: { model.setSyncMedia($0) }
                ))
                Stepper(
                    "Max image size: \(model.maxImageBytes / 1_048_576) MiB",
                    value: Binding(
                        get: { model.maxImageBytes },
                        set: { model.setMaxImageBytes($0) }
                    ),
                    in: 65_536...MacroidConstants.maxClipboardImageBytes,
                    step: 1_048_576
                )
                .disabled(!model.syncMedia)
                Stepper(
                    "Max image dimension: \(model.maxImageDimension) px",
                    value: Binding(
                        get: { model.maxImageDimension },
                        set: { model.setMaxImageDimension($0) }
                    ),
                    in: 64...MacroidConstants.maxClipboardImageDimension,
                    step: 256
                )
                .disabled(!model.syncMedia)
                Text("Images larger than the cap are downscaled before sending. Peers without clipboard.image stay text-only.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var notificationsTab: some View {
        settingsForm {
            Section("Notifications") {
                Toggle("Show mirrored Android notifications", isOn: Binding(
                    get: { model.showMirroredNotifications },
                    set: { model.setShowMirroredNotifications($0) }
                ))
                Text("When enabled, notifications posted on the paired phone appear as Mac banners. Dismissing a banner or clicking an action is sent back to the phone.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Text("Notification content redaction is controlled on the Android phone.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var quickActionsTab: some View {
        settingsForm {
            Section("Quick Actions") {
                Text("Remote actions stay denied until you grant each one. Macroid never runs arbitrary shell commands.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                ForEach(QuickAction.allCases, id: \.rawValue) { action in
                    Toggle(action.displayName, isOn: Binding(
                        get: { model.isActionAllowed(action) },
                        set: { model.setActionAllowed(action, $0) }
                    ))
                }
            }
        }
    }

    private var screenTab: some View {
        settingsForm {
            Section("Mac screen view") {
                Text(model.screenViewStatusMessage ?? ScreenCapturePermissionCopy.missing)
                    .foregroundStyle(model.screenRecordingGranted ? Color.primary : Color.red)
                    .fixedSize(horizontal: false, vertical: true)
                Text("The paired phone can open a view-only stream of this Mac. Remote click and keyboard control are not included yet.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                if !model.screenRecordingGranted {
                    Button("Grant Screen Recording…") {
                        model.requestScreenRecordingPermission()
                    }
                    Text("macOS requires Screen Recording permission before Macroid can capture the display. After granting it, you may need to quit and reopen Macroid.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    Button("Refresh Permission Status") {
                        model.refreshScreenRecordingPermission()
                    }
                }
            }
        }
        .onAppear {
            model.refreshScreenRecordingPermission()
        }
    }

    private var devicesTab: some View {
        settingsForm {
            Section("Paired devices") {
                if model.pairedPeers.isEmpty {
                    Text("No devices paired yet.")
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(model.pairedPeers) { peer in
                        HStack {
                            VStack(alignment: .leading, spacing: 2) {
                                Text(peer.deviceName)
                                Text(peer.displayHost)
                                    .font(.caption)
                                    .foregroundStyle(.secondary)
                            }
                            Spacer()
                            Button("Unpair / Revoke", role: .destructive) {
                                peerPendingUnpair = peer
                            }
                            .disabled(model.isBusy)
                        }
                    }
                }
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Text("Pairing tokens are stored in the macOS Keychain.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Image(systemName: "questionmark.circle")
                        .foregroundStyle(.secondary)
                        .help("Device tokens stay in the Keychain under service dev.macroid.tokens.")
                        .accessibilityLabel("Keychain storage details")
                }
            }
        }
    }

    private var advancedTab: some View {
        settingsForm {
            Section("Tailscale") {
                LabeledContent("Status") {
                    Text(model.status == .tailscaleOffline ? "Offline" : "Online")
                }
                LabeledContent("This Mac") {
                    Text(model.tailscaleStatusLine)
                        .textSelection(.enabled)
                }
                if let selfStatus = model.tailscaleSelf {
                    LabeledContent("MagicDNS") {
                        Text(selfStatus.dnsName.isEmpty ? "Unavailable" : selfStatus.dnsName)
                            .textSelection(.enabled)
                    }
                    if let ip = selfStatus.tailscaleIPs.first {
                        LabeledContent("Tailscale IP") {
                            Text(ip)
                                .textSelection(.enabled)
                        }
                    }
                }
                Text("Android clients need MagicDNS (*.ts.net), for example my-mac.tailnet.ts.net.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Button("Refresh Tailscale Status") {
                    Task { await model.refreshTailscale() }
                }
            }

            Section("Server") {
                HStack {
                    TextField("Port", text: Binding(
                        get: { model.portDraft },
                        set: { model.portDraft = $0 }
                    ))
                    .frame(width: 80)
                    .accessibilityLabel("Server port")
                    Button("Apply Port") {
                        Task { await model.applyPortDraft() }
                    }
                }
                Text("Default port is 17490. The host listens on the Tailscale interface only.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder
    private func settingsForm<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        Form {
            content()
            if let error = model.lastError {
                Section {
                    Text(error)
                        .foregroundStyle(.red)
                }
            }
        }
        .formStyle(.grouped)
    }
}
