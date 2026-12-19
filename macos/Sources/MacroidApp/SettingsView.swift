import AppKit
import MacroidProtocol
import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        Form {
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

            Section("Sync") {
                Toggle("Auto-sync clipboard", isOn: Binding(
                    get: { model.autoSync },
                    set: { model.setAutoSync($0) }
                ))
                Toggle("Sync clipboard images and rich text", isOn: Binding(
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
                Toggle("Launch at login", isOn: Binding(
                    get: { model.launchAtLogin },
                    set: { model.setLaunchAtLogin($0) }
                ))
                Toggle("Show mirrored Android notifications", isOn: Binding(
                    get: { model.showMirroredNotifications },
                    set: { model.setShowMirroredNotifications($0) }
                ))
                Text("When enabled, notifications posted on the paired phone appear as Mac banners. Dismissing a banner or clicking an action is sent back to the phone.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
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
                                Task { await model.unpair(peer) }
                            }
                            .disabled(model.isBusy)
                        }
                    }
                }
                Text("Device tokens stay in the Keychain under service dev.macroid.tokens.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }

            if let error = model.lastError {
                Section {
                    Text(error)
                        .foregroundStyle(.red)
                }
            }
        }
        .formStyle(.grouped)
        .frame(minWidth: 460, minHeight: 420)
        .padding()
        .task {
            await model.start()
        }
        .onAppear {
            NSApp.activate(ignoringOtherApps: true)
        }
    }
}
