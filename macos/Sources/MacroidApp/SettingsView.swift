import AppKit
import MacroidProtocol
import MacroidControl
import MacroidScreen
import MacroidTerminal
import SwiftUI

enum SettingsPane: String, CaseIterable, Identifiable, Hashable {
    case general
    case clipboard
    case notifications
    case quickActions
    case screen
    case terminal
    case devices
    case advanced

    var id: String { rawValue }

    var title: String {
        switch self {
        case .general: return "General"
        case .clipboard: return "Clipboard"
        case .notifications: return "Notifications"
        case .quickActions: return "Quick Actions"
        case .screen: return "Screen"
        case .terminal: return "Terminal"
        case .devices: return "Devices"
        case .advanced: return "Advanced"
        }
    }

    var symbol: String {
        switch self {
        case .general: return "gearshape"
        case .clipboard: return "doc.on.clipboard"
        case .notifications: return "bell"
        case .quickActions: return "bolt"
        case .screen: return "rectangle.on.rectangle"
        case .terminal: return "terminal"
        case .devices: return "laptopcomputer.and.iphone"
        case .advanced: return "slider.horizontal.3"
        }
    }

    var subtitle: String {
        switch self {
        case .general: return "Startup and how Macroid launches on this Mac."
        case .clipboard: return "Sync behavior and media size limits."
        case .notifications: return "Mirrored Android banners on this Mac."
        case .quickActions: return "Remote actions stay denied until you grant them."
        case .screen: return "Mac display stream and optional remote control for the paired phone."
        case .terminal: return "Paired phone can run commands in a Mac shell."
        case .devices: return "Phones that can sync with this Mac."
        case .advanced: return "Tailscale reachability and the local host port."
        }
    }
}

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var pane: SettingsPane = .general
    @State private var columns: NavigationSplitViewVisibility = .all
    @State private var peerPendingUnpair: PairedPeer?
    @State private var confirmEnablePhoneTerminal = false
    @State private var confirmEnableScreenControl = false

    init(initialPane: SettingsPane = .general) {
        _pane = State(initialValue: initialPane)
    }

    private var paneSelection: Binding<SettingsPane?> {
        Binding(
            get: { pane },
            set: { if let newValue = $0 { pane = newValue } }
        )
    }

    var body: some View {
        NavigationSplitView(columnVisibility: $columns) {
            List(SettingsPane.allCases, selection: paneSelection) { item in
                Label(item.title, systemImage: item.symbol)
                    .tag(item)
            }
            .listStyle(.sidebar)
            .navigationSplitViewColumnWidth(min: 168, ideal: 188, max: 220)
            .toolbar(removing: .sidebarToggle)
        } detail: {
            settingsDetail
        }
        .onChange(of: columns) { _, newValue in
            if newValue != .all {
                columns = .all
            }
        }
        .frame(minWidth: MacroidTheme.settingsMinWidth, minHeight: MacroidTheme.settingsMinHeight)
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

    private var settingsDetail: some View {
        VStack(alignment: .leading, spacing: 0) {
            VStack(alignment: .leading, spacing: 4) {
                Text(pane.title)
                    .font(.title2.weight(.semibold))
                Text(pane.subtitle)
                    .font(.callout)
                    .foregroundStyle(.secondary)
            }
            .padding(.horizontal, 20)
            .padding(.top, 18)
            .padding(.bottom, 8)

            Form {
                paneContent
                if let error = model.lastError {
                    Section {
                        MacroidStatusBanner(text: error, isError: true)
                    }
                }
            }
            .formStyle(.grouped)
        }
        .navigationTitle("Settings")
    }

    @ViewBuilder
    private var paneContent: some View {
        switch pane {
        case .general:
            generalTab
        case .clipboard:
            clipboardTab
        case .notifications:
            notificationsTab
        case .quickActions:
            quickActionsTab
        case .screen:
            screenTab
        case .terminal:
            terminalTab
        case .devices:
            devicesTab
        case .advanced:
            advancedTab
        }
    }

    private var generalTab: some View {
        Section("Startup") {
            Toggle("Launch at login", isOn: Binding(
                get: { model.launchAtLogin },
                set: { model.setLaunchAtLogin($0) }
            ))
            Text("Macroid stays in the menu bar. Launch at login starts the host after you sign in.")
                .font(.caption)
                .foregroundStyle(.secondary)
        }
    }

    private var clipboardTab: some View {
        Group {
            Section("Sync") {
                Toggle("Auto-sync clipboard", isOn: Binding(
                    get: { model.autoSync },
                    set: { model.setAutoSync($0) }
                ))
                Toggle("Sync images and rich text", isOn: Binding(
                    get: { model.syncMedia },
                    set: { model.setSyncMedia($0) }
                ))
            }
            Section("Image limits") {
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
        Section("Mirroring") {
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

    private var quickActionsTab: some View {
        Section("Allowlist") {
            Text("Remote actions stay denied until you grant each one. Quick actions never run arbitrary shell commands.")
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

    private var screenTab: some View {
        Section("Mac screen view") {
            Toggle("Allow screen view", isOn: Binding(
                get: { model.allowScreenView },
                set: { model.setAllowScreenView($0) }
            ))
            Text("Off by default. The paired phone can view this Mac only after you turn this on.")
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(model.screenViewStatusMessage ?? ScreenCapturePermissionCopy.disabled)
                .foregroundStyle(model.allowScreenView && !model.screenRecordingGranted ? Color.red : Color.primary)
                .fixedSize(horizontal: false, vertical: true)
            Text("The paired phone can open a stream of this Mac after you turn on Allow screen view. Pointer and keyboard control stay off until you also turn on Allow screen control.")
                .font(.caption)
                .foregroundStyle(.secondary)
            if model.screenStreamActive {
                Button("Stop viewing") {
                    model.stopScreenViewFromHost()
                }
            }
            if model.allowScreenView && !model.screenRecordingGranted {
                Button("Grant Screen Recording…") {
                    model.requestScreenRecordingPermission()
                }
                Text("macOS requires Screen Recording permission before Macroid can capture the display. After granting it, you may need to quit and reopen Macroid.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else if model.allowScreenView {
                Button("Refresh Permission Status") {
                    model.refreshScreenRecordingPermission()
                }
            }
            Toggle("Allow screen control", isOn: Binding(
                get: { model.allowScreenControl },
                set: { enabled in
                    if enabled {
                        confirmEnableScreenControl = true
                    } else {
                        model.setAllowScreenControl(false)
                    }
                }
            ))
            Text("Off by default. The paired phone can click and type on this Mac only after you turn this on, Allow screen view is on, and the phone is viewing the screen.")
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(model.screenControlStatusMessage ?? ScreenControlPermissionCopy.disabled)
                .foregroundStyle(model.allowScreenControl && !model.accessibilityGranted ? Color.red : Color.primary)
                .fixedSize(horizontal: false, vertical: true)
            if model.allowScreenControl && !model.accessibilityGranted {
                Button("Grant Accessibility…") {
                    model.requestAccessibilityPermission()
                }
                Text("macOS requires Accessibility permission before Macroid can move the pointer or type. After granting it, you may need to quit and reopen Macroid.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else if model.allowScreenControl {
                Button("Refresh Accessibility Status") {
                    model.refreshAccessibilityPermission()
                }
            }
            if model.screenControlActive {
                Button("Stop control") {
                    model.stopScreenControlFromHost()
                }
            }
        }
        .confirmationDialog(
            "Allow the paired phone to click and type on this Mac?",
            isPresented: $confirmEnableScreenControl,
            titleVisibility: .visible
        ) {
            Button("Allow screen control") {
                model.setAllowScreenControl(true)
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Whoever holds the pairing token can move the pointer and type while viewing this Mac. Leave this off unless you want remote control.")
        }
        .onAppear {
            model.refreshScreenRecordingPermission()
            model.refreshAccessibilityPermission()
        }
    }

    private var terminalTab: some View {
        Section("Phone terminal") {
            Toggle("Allow phone terminal", isOn: Binding(
                get: { model.allowPhoneTerminal },
                set: { enabled in
                    if enabled {
                        confirmEnablePhoneTerminal = true
                    } else {
                        model.setAllowPhoneTerminal(false)
                    }
                }
            ))
            Text(model.terminalStatusMessage ?? TerminalPermissionCopy.disabled)
                .foregroundStyle(model.allowPhoneTerminal ? Color.primary : Color.red)
                .fixedSize(horizontal: false, vertical: true)
            Text("Commands run in the Mac login shell as your user. The session starts in your home folder and keeps the working directory until the phone disconnects, unpairs, or this setting is turned off. Leave this off unless you want the paired phone to run commands. Pointer and keyboard control are a separate Screen setting.")
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(TerminalPermissionCopy.inheritedPermissions)
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            if model.terminalCommandRunning {
                if let command = model.terminalCommandText, !command.isEmpty {
                    Text(command)
                        .font(.caption.monospaced())
                        .textSelection(.enabled)
                }
                Button("Stop") {
                    model.stopTerminalFromHost()
                }
            }
        }
        .confirmationDialog(
            "Allow the paired phone to run commands on this Mac?",
            isPresented: $confirmEnablePhoneTerminal,
            titleVisibility: .visible
        ) {
            Button("Allow phone terminal") {
                model.setAllowPhoneTerminal(true)
            }
            Button("Cancel", role: .cancel) {}
        } message: {
            Text("Whoever holds the pairing token can run a shell as your Mac user. \(TerminalPermissionCopy.inheritedPermissions)")
        }
    }

    private var devicesTab: some View {
        Section("Paired devices") {
            if model.pairedPeers.isEmpty {
                MacroidEmptyState(
                    symbol: "iphone.slash",
                    title: "No devices paired yet",
                    message: "Open the menu bar extra and choose Pair a Phone to connect an Android device."
                )
            } else {
                ForEach(model.pairedPeers) { peer in
                    HStack(spacing: 12) {
                        Image(systemName: "iphone")
                            .font(.title3)
                            .foregroundStyle(.secondary)
                            .frame(width: 28)
                            .accessibilityHidden(true)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(peer.deviceName)
                                .font(.body.weight(.medium))
                            Text(peer.displayHost)
                                .font(.caption)
                                .foregroundStyle(.secondary)
                                .textSelection(.enabled)
                        }
                        Spacer()
                        Button("Unpair / Revoke", role: .destructive) {
                            peerPendingUnpair = peer
                        }
                        .disabled(model.isBusy)
                    }
                    .padding(.vertical, 4)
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

    private var advancedTab: some View {
        Group {
            Section("Tailscale") {
                LabeledContent("Status") {
                    Text(model.status == .tailscaleOffline ? "Offline" : "Online")
                        .foregroundStyle(model.status == .tailscaleOffline ? Color.red : Color.primary)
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
}
