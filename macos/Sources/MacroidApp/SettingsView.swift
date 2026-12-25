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
        case .general: return "slider.horizontal.3"
        case .clipboard: return "doc.on.clipboard"
        case .notifications: return "bell"
        case .quickActions: return "bolt"
        case .screen: return "rectangle.on.rectangle"
        case .terminal: return "terminal"
        case .devices: return "laptopcomputer.and.iphone"
        case .advanced: return "gauge.with.dots.needle.33percent"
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
    @State private var peerPendingUnpair: PairedPeer?
    @State private var confirmEnablePhoneTerminal = false
    @State private var confirmEnableScreenControl = false

    init(initialPane: SettingsPane = .general) {
        _pane = State(initialValue: initialPane)
    }

    var body: some View {
        HStack(spacing: 0) {
            sidebar
            Rectangle()
                .fill(MacroidTheme.cardStroke)
                .frame(width: 1)
            settingsDetail
        }
        .background(MacroidTheme.background)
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

    private static let sidebarSections: [(title: String, panes: [SettingsPane])] = [
        ("App", [.general, .clipboard, .notifications]),
        ("Phone access", [.quickActions, .screen, .terminal]),
        ("System", [.devices, .advanced])
    ]

    private var sidebar: some View {
        VStack(alignment: .leading, spacing: 2) {
            HStack(spacing: 9) {
                Image(systemName: "slider.horizontal.3")
                    .font(.system(size: 12, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 24, height: 24)
                    .background(MacroidTheme.accent, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                    .accessibilityHidden(true)
                Text("Settings")
                    .font(.system(size: 14, weight: .semibold))
            }
            .padding(.horizontal, 8)
            .padding(.bottom, 4)

            ForEach(Self.sidebarSections, id: \.title) { section in
                Text(section.title)
                    .font(.system(size: 11, weight: .medium))
                    .foregroundStyle(MacroidTheme.secondaryText)
                    .padding(.horizontal, 10)
                    .padding(.top, 14)
                    .padding(.bottom, 3)
                ForEach(section.panes) { item in
                    sidebarItem(item)
                }
            }
            Spacer(minLength: 0)
        }
        .padding(10)
        .frame(width: 200)
        .frame(maxHeight: .infinity, alignment: .top)
        .background(MacroidTheme.sidebar)
        .focusable()
        .focusEffectDisabled()
        .onMoveCommand(perform: moveSelection)
    }

    private func sidebarItem(_ item: SettingsPane) -> some View {
        Button {
            pane = item
        } label: {
            HStack(spacing: 9) {
                Image(systemName: item.symbol)
                    .font(.system(size: 12))
                    .foregroundStyle(pane == item ? MacroidTheme.accent : MacroidTheme.secondaryText)
                    .frame(width: 18)
                Text(item.title)
                    .font(.system(size: 13, weight: pane == item ? .medium : .regular))
                Spacer(minLength: 0)
            }
            .padding(.horizontal, 8)
            .frame(height: 28)
            .background(
                pane == item ? MacroidTheme.selectedFill : Color.clear,
                in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous)
            )
            .contentShape(Rectangle())
        }
        .buttonStyle(.plain)
        .accessibilityAddTraits(pane == item ? .isSelected : [])
    }

    private func moveSelection(_ direction: MoveCommandDirection) {
        let order = Self.sidebarSections.flatMap(\.panes)
        guard let index = order.firstIndex(of: pane) else { return }
        switch direction {
        case .up where index > 0: pane = order[index - 1]
        case .down where index < order.count - 1: pane = order[index + 1]
        default: break
        }
    }

    private var settingsDetail: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 18) {
                VStack(alignment: .leading, spacing: 4) {
                    Text(pane.title)
                        .font(.system(size: 20, weight: .semibold))
                    Text(pane.subtitle)
                        .font(.system(size: 12.5))
                        .foregroundStyle(MacroidTheme.secondaryText)
                }
                .padding(.horizontal, 4)

                paneContent

                if let error = model.lastError {
                    MacroidStatusBanner(text: error, isError: true)
                }
            }
            .frame(maxWidth: 620, alignment: .leading)
            .padding(22)
            .frame(maxWidth: .infinity)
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

    private func switchRow(_ title: String, subtitle: String? = nil, isOn: Binding<Bool>) -> some View {
        MacroidRow(title: title, subtitle: subtitle) {
            Toggle(isOn: isOn) { EmptyView() }
                .toggleStyle(MacroidSwitchStyle())
                .accessibilityLabel(title)
        }
    }

    private func note(_ text: String) -> some View {
        Text(text)
            .font(.system(size: 11.5))
            .foregroundStyle(MacroidTheme.secondaryText)
            .fixedSize(horizontal: false, vertical: true)
            .padding(.horizontal, 4)
    }

    private var generalTab: some View {
        MacroidGroup("Startup") {
            switchRow(
                "Launch at login",
                subtitle: "Macroid stays in the menu bar. Launch at login starts the host after you sign in.",
                isOn: Binding(get: { model.launchAtLogin }, set: { model.setLaunchAtLogin($0) })
            )
        }
    }

    @ViewBuilder
    private var clipboardTab: some View {
        MacroidGroup("Sync") {
            switchRow(
                "Auto-sync clipboard",
                subtitle: "Keep the Mac and phone clipboards in step.",
                isOn: Binding(get: { model.autoSync }, set: { model.setAutoSync($0) })
            )
            MacroidDivider()
            switchRow(
                "Sync images and rich text",
                subtitle: "Peers without clipboard.image stay text-only.",
                isOn: Binding(get: { model.syncMedia }, set: { model.setSyncMedia($0) })
            )
        }
        MacroidGroup("Image limits") {
            MacroidRow(title: "Max image size", subtitle: "Larger images are downscaled before sending.") {
                Text("\(model.maxImageBytes / 1_048_576) MiB")
                    .monospacedDigit()
                Stepper(
                    "Max image size",
                    value: Binding(
                        get: { model.maxImageBytes },
                        set: { model.setMaxImageBytes($0) }
                    ),
                    in: 65_536...MacroidConstants.maxClipboardImageBytes,
                    step: 1_048_576
                )
                .labelsHidden()
            }
            .disabled(!model.syncMedia)
            MacroidDivider()
            MacroidRow(title: "Max image dimension", subtitle: "Longest side, in pixels.") {
                Text("\(model.maxImageDimension) px")
                    .monospacedDigit()
                Stepper(
                    "Max image dimension",
                    value: Binding(
                        get: { model.maxImageDimension },
                        set: { model.setMaxImageDimension($0) }
                    ),
                    in: 64...MacroidConstants.maxClipboardImageDimension,
                    step: 256
                )
                .labelsHidden()
            }
            .disabled(!model.syncMedia)
        }
    }

    @ViewBuilder
    private var notificationsTab: some View {
        MacroidGroup("Mirroring") {
            switchRow(
                "Show mirrored Android notifications",
                subtitle: "Phone notifications appear as Mac banners. Dismissals and actions are sent back to the phone.",
                isOn: Binding(
                    get: { model.showMirroredNotifications },
                    set: { model.setShowMirroredNotifications($0) }
                )
            )
            if model.showMirroredNotifications && !model.pairedPeers.isEmpty && Bundle.main.bundleURL.pathExtension == "app" {
                MacroidDivider()
                MacroidRow(symbol: "bell.badge", title: "Mac notifications", subtitle: "Manage banner permissions in System Settings.") {
                    Button("Open Settings…") { model.openNotificationGuide() }
                        .buttonStyle(.macroid)
                }
            }
        }
        note("Notification content redaction is controlled on the Android phone.")
    }

    @ViewBuilder
    private var quickActionsTab: some View {
        MacroidGroup("Allowlist") {
            ForEach(QuickAction.allCases, id: \.rawValue) { action in
                if action != QuickAction.allCases.first {
                    MacroidDivider()
                }
                switchRow(
                    action.displayName,
                    isOn: Binding(
                        get: { model.isActionAllowed(action) },
                        set: { model.setActionAllowed(action, $0) }
                    )
                )
            }
        }
        note("Remote actions stay denied until you grant each one. Quick actions never run arbitrary shell commands.")
    }

    @ViewBuilder
    private var screenTab: some View {
        MacroidGroup("Mac screen view") {
            switchRow(
                "Allow screen view",
                subtitle: "Off by default. The paired phone can view this Mac only after you turn this on.",
                isOn: Binding(get: { model.allowScreenView }, set: { model.setAllowScreenView($0) })
            )
            MacroidDivider()
            MacroidRow(
                symbol: model.allowScreenView && !model.screenRecordingGranted ? "exclamationmark.triangle" : "rectangle.dashed.badge.record",
                title: "Screen Recording",
                subtitle: model.screenViewStatusMessage ?? ScreenCapturePermissionCopy.disabled
            ) {
                if model.screenStreamActive {
                    Button("Stop viewing") { model.stopScreenViewFromHost() }
                        .buttonStyle(.macroidPrimary)
                }
                if model.allowScreenView && !model.screenRecordingGranted {
                    Button("Grant…") { model.requestScreenRecordingPermission() }
                        .buttonStyle(.macroidPrimary)
                        .accessibilityLabel("Grant Screen Recording")
                } else if model.allowScreenView {
                    Button("Refresh") { model.refreshScreenRecordingPermission() }
                        .buttonStyle(.macroid)
                        .accessibilityLabel("Refresh Permission Status")
                }
            }
        }
        .onAppear {
            model.refreshScreenRecordingPermission()
            model.refreshAccessibilityPermission()
        }

        MacroidGroup("Remote control") {
            switchRow(
                "Allow screen control",
                subtitle: "Off by default. Clicking and typing also needs screen view on and the phone viewing.",
                isOn: Binding(
                    get: { model.allowScreenControl },
                    set: { enabled in
                        if enabled {
                            confirmEnableScreenControl = true
                        } else {
                            model.setAllowScreenControl(false)
                        }
                    }
                )
            )
            MacroidDivider()
            MacroidRow(
                symbol: model.allowScreenControl && !model.accessibilityGranted ? "exclamationmark.triangle" : "cursorarrow",
                title: "Accessibility",
                subtitle: model.screenControlStatusMessage ?? ScreenControlPermissionCopy.disabled
            ) {
                if model.screenControlActive {
                    Button("Stop control") { model.stopScreenControlFromHost() }
                        .buttonStyle(.macroidPrimary)
                }
                if model.allowScreenControl && !model.accessibilityGranted {
                    Button("Grant…") { model.requestAccessibilityPermission() }
                        .buttonStyle(.macroidPrimary)
                        .accessibilityLabel("Grant Accessibility")
                } else if model.allowScreenControl {
                    Button("Refresh") { model.refreshAccessibilityPermission() }
                        .buttonStyle(.macroid)
                        .accessibilityLabel("Refresh Accessibility Status")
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

        note("macOS asks for Screen Recording and Accessibility separately. After granting either, you may need to quit and reopen Macroid.")
    }

    @ViewBuilder
    private var terminalTab: some View {
        MacroidGroup("Phone terminal") {
            switchRow(
                "Allow phone terminal",
                subtitle: model.terminalStatusMessage ?? TerminalPermissionCopy.disabled,
                isOn: Binding(
                    get: { model.allowPhoneTerminal },
                    set: { enabled in
                        if enabled {
                            confirmEnablePhoneTerminal = true
                        } else {
                            model.setAllowPhoneTerminal(false)
                        }
                    }
                )
            )
            if model.terminalCommandRunning {
                MacroidDivider()
                MacroidRow(symbol: "terminal", title: "Running", subtitle: model.terminalCommandText) {
                    Button("Stop") { model.stopTerminalFromHost() }
                        .buttonStyle(.macroidPrimary)
                }
                .textSelection(.enabled)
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

        note("Commands run in the Mac login shell as your user. The session starts in your home folder and keeps the working directory until the phone disconnects, unpairs, or this setting is turned off. Leave this off unless you want the paired phone to run commands. Pointer and keyboard control are a separate Screen setting.")
        note(TerminalPermissionCopy.inheritedPermissions)
    }

    @ViewBuilder
    private var devicesTab: some View {
        MacroidGroup("Paired devices") {
            if model.pairedPeers.isEmpty {
                MacroidEmptyState(
                    symbol: "iphone.slash",
                    title: "No devices paired yet",
                    message: "Open the menu bar extra and choose Pair a Phone to connect an Android device."
                )
            } else {
                ForEach(model.pairedPeers) { peer in
                    if peer.id != model.pairedPeers.first?.id {
                        MacroidDivider()
                    }
                    MacroidRow(symbol: "iphone", title: peer.deviceName, subtitle: peer.displayHost) {
                        Button("Unpair / Revoke", role: .destructive) {
                            peerPendingUnpair = peer
                        }
                        .buttonStyle(.macroid)
                        .disabled(model.isBusy)
                    }
                }
            }
        }
        note("Pairing tokens are stored in the macOS Keychain under service dev.macroid.tokens.")
    }

    @ViewBuilder
    private var advancedTab: some View {
        MacroidGroup("Tailscale") {
            MacroidRow(title: "Status") {
                Text(model.status == .tailscaleOffline ? "Offline" : "Online")
                    .foregroundStyle(model.status == .tailscaleOffline ? MacroidTheme.danger : MacroidTheme.success)
                Button("Refresh") {
                    Task { await model.refreshTailscale() }
                }
                .buttonStyle(.macroid)
                .accessibilityLabel("Refresh Tailscale Status")
            }
            MacroidDivider()
            valueRow("This Mac", model.tailscaleStatusLine)
            if let selfStatus = model.tailscaleSelf {
                MacroidDivider()
                valueRow("MagicDNS", selfStatus.dnsName.isEmpty ? "Unavailable" : selfStatus.dnsName)
                if let ip = selfStatus.tailscaleIPs.first {
                    MacroidDivider()
                    valueRow("Tailscale IP", ip)
                }
            }
        }
        note("Android clients need MagicDNS (*.ts.net), for example my-mac.tailnet.ts.net.")

        MacroidGroup("Server") {
            MacroidRow(title: "Port", subtitle: "Default is 17490. The host listens on the Tailscale interface only.") {
                TextField("Port", text: Binding(
                    get: { model.portDraft },
                    set: { model.portDraft = $0 }
                ))
                .textFieldStyle(.plain)
                .multilineTextAlignment(.trailing)
                .padding(.horizontal, 8)
                .padding(.vertical, 5)
                .frame(width: 80)
                .background(MacroidTheme.controlFill, in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous))
                .accessibilityLabel("Server port")
                Button("Apply") {
                    Task { await model.applyPortDraft() }
                }
                .buttonStyle(.macroid)
                .accessibilityLabel("Apply Port")
            }
        }
    }

    private func valueRow(_ title: String, _ value: String) -> some View {
        MacroidRow(title: title) {
            Text(value)
                .font(.system(size: 12))
                .foregroundStyle(MacroidTheme.secondaryText)
                .textSelection(.enabled)
        }
    }
}
