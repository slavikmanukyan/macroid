import AppKit
import MacroidProtocol
import MacroidControl
import MacroidScreen
import MacroidTerminal
import SwiftUI

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: MacroidTheme.stack) {
                headerBar
                statusNotice
                screenPermissionBanner
                terminalStatusBanner
                if model.pairedPeers.isEmpty {
                    onboardingCard
                }
                TransferSection()
                deviceGroup
                clipboardGroup
                inlineStatusBanner
                fileHistorySection
                historySection
                footer
            }
            .padding(MacroidTheme.inset)
        }
        // A ScrollView has no intrinsic height, so a max height alone lets the
        // menu bar popup collapse to a sliver.
        .frame(width: MacroidTheme.popoverWidth, height: MacroidTheme.popoverMaxHeight)
        .background(MacroidTheme.background)
        .task {
            await model.start()
        }
    }

    private var headerBar: some View {
        HStack(alignment: .center, spacing: 9) {
            Image(systemName: model.menuBarSymbol)
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: 24, height: 24)
                .background(MacroidTheme.accent, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                .accessibilityHidden(true)
            Text("Macroid")
                .font(.system(size: 14, weight: .semibold))
            Spacer(minLength: 8)
            StatusPill(status: model.status)
            SettingsLink {
                Image(systemName: "gearshape")
                    .font(.system(size: 13))
                    .frame(width: 22, height: 22)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.macroidLink)
            .help("Settings")
            .accessibilityLabel("Settings")
            .keyboardShortcut(",", modifiers: .command)
        }
        .padding(.horizontal, 2)
    }

    /// The header pill names the state. Anything but connected also explains it.
    @ViewBuilder
    private var statusNotice: some View {
        if model.status != .connected {
            MacroidNotice(
                emphasis: model.status == .tailscaleOffline ? .error : .standard,
                symbol: model.status.badgeSymbol,
                title: model.status.title,
                message: model.status.detail
            ) { EmptyView() }
        }
    }

    private var deviceGroup: some View {
        MacroidGroup("Devices") {
            if let peer = model.activePeer {
                MacroidRow(symbol: "iphone", title: peer.deviceName, subtitle: peer.displayHost)
            } else {
                MacroidRow(symbol: "iphone.slash", title: "No phone paired", subtitle: "Pair a phone to start clipboard sync.")
            }
            MacroidDivider()
            MacroidRow(symbol: "laptopcomputer", title: "This Mac", subtitle: model.tailscaleStatusLine)
                .textSelection(.enabled)
        }
    }

    private var onboardingCard: some View {
        MacroidCard(emphasis: .accent) {
            VStack(alignment: .leading, spacing: 12) {
                Text("Connect your Android phone")
                    .font(.subheadline.weight(.semibold))
                VStack(alignment: .leading, spacing: 8) {
                    onboardingStep(1, "Install Tailscale on this Mac and your phone.")
                    onboardingStep(2, "Open Macroid on your phone.")
                    onboardingStep(3, "Scan the QR code or paste the pairing link.")
                }
                Button {
                    beginPairing()
                } label: {
                    Label("Pair a Phone…", systemImage: "qrcode")
                        .frame(maxWidth: .infinity)
                }
                .buttonStyle(.macroidPrimary)
                .accessibilityHint("Opens the pairing window with a QR code")
            }
        }
        .accessibilityElement(children: .contain)
    }

    private func onboardingStep(_ number: Int, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 10) {
            Text("\(number)")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.white)
                .frame(width: 18, height: 18)
                .background(MacroidTheme.accent, in: Circle())
            Text(text)
                .font(.caption)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    @ViewBuilder
    private var screenPermissionBanner: some View {
        if model.allowScreenControl && !model.accessibilityGranted {
            MacroidNotice(
                emphasis: .warning,
                symbol: "hand.raised",
                title: "Accessibility required",
                message: ScreenControlPermissionCopy.missing
            ) {
                Button("Grant Accessibility…") {
                    model.requestAccessibilityPermission()
                }
                .buttonStyle(.macroidPrimary)
            }
        } else if model.screenControlActive {
            MacroidNotice(
                emphasis: .accent,
                symbol: "cursorarrow.click",
                title: "Phone is controlling this Mac",
                message: ScreenControlPermissionCopy.active
            ) {
                HStack(spacing: 8) {
                    Button("Stop control") {
                        model.stopScreenControlFromHost()
                    }
                    .buttonStyle(.macroidPrimary)
                    Button("Stop viewing") {
                        model.stopScreenViewFromHost()
                    }
                    .buttonStyle(.macroid)
                }
            }
        } else if model.allowScreenView && !model.screenRecordingGranted {
            MacroidNotice(
                emphasis: .warning,
                symbol: "rectangle.dashed.badge.record",
                title: "Screen Recording required",
                message: ScreenCapturePermissionCopy.missing
            ) {
                Button("Grant Screen Recording…") {
                    model.requestScreenRecordingPermission()
                }
                .buttonStyle(.macroidPrimary)
            }
        } else if model.screenStreamActive {
            MacroidNotice(
                emphasis: .accent,
                symbol: "eye",
                title: "Phone is viewing this Mac",
                message: ScreenCapturePermissionCopy.streaming
            ) {
                Button("Stop viewing") {
                    model.stopScreenViewFromHost()
                }
                .buttonStyle(.macroidPrimary)
            }
        }
    }

    @ViewBuilder
    private var terminalStatusBanner: some View {
        if model.terminalCommandRunning {
            MacroidNotice(
                emphasis: .accent,
                symbol: "terminal",
                title: "Phone is running a command",
                message: TerminalPermissionCopy.running
            ) {
                VStack(alignment: .leading, spacing: 8) {
                    if let command = model.terminalCommandText, !command.isEmpty {
                        Text(command)
                            .font(.caption.monospaced())
                            .textSelection(.enabled)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    Button("Stop") {
                        model.stopTerminalFromHost()
                    }
                    .buttonStyle(.macroidPrimary)
                }
            }
        }
    }

    private var clipboardGroup: some View {
        MacroidGroup("Clipboard and files") {
            MacroidRow(title: "Auto-sync clipboard", subtitle: "Keep the Mac and phone clipboards in step.") {
                Toggle(isOn: Binding(
                    get: { model.autoSync },
                    set: { model.setAutoSync($0) }
                )) {
                    EmptyView()
                }
                .toggleStyle(MacroidSwitchStyle())
                .accessibilityLabel("Auto-sync clipboard")
                .accessibilityHint("Turns automatic clipboard sync on or off")
            }
            if !model.pairedPeers.isEmpty {
                MacroidDivider()
                primaryActions
                    .padding(MacroidTheme.cardPadding)
            }
            quickActionsSummary
        }
    }

    private var primaryActions: some View {
        HStack(spacing: 8) {
            Button {
                Task { await model.pushClipboardNow() }
            } label: {
                Label("Push", systemImage: "doc.on.clipboard")
                    .frame(maxWidth: .infinity)
            }
            .keyboardShortcut("p", modifiers: [.command])
            .disabled(model.status == .tailscaleOffline)
            .help("Push clipboard to the phone")
            .accessibilityLabel("Push Clipboard")

            Button {
                model.chooseAndSendFile()
            } label: {
                Label("Send File…", systemImage: "square.and.arrow.up")
                    .frame(maxWidth: .infinity)
            }
            .disabled(model.status == .tailscaleOffline || model.activePeer == nil)

            Button {
                beginFileExplorer()
            } label: {
                Label("Phone Files…", systemImage: "folder")
                    .frame(maxWidth: .infinity)
            }
            .disabled(model.activePeer == nil)
            .accessibilityHint("Opens the phone file explorer")
        }
        .buttonStyle(.macroid)
    }

    @ViewBuilder
    private var quickActionsSummary: some View {
        let granted = QuickAction.allCases.filter { model.isActionAllowed($0) }
        if let summary = MenuBarPresentation.quickActionsSummary(grantedDisplayNames: granted.map(\.displayName)) {
            MacroidDivider()
            HStack(alignment: .firstTextBaseline, spacing: 8) {
                Image(systemName: "bolt")
                    .accessibilityHidden(true)
                Text(summary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .font(.system(size: 11.5))
            .foregroundStyle(MacroidTheme.secondaryText)
            .padding(.horizontal, MacroidTheme.cardPadding)
            .padding(.vertical, 8)
            .accessibilityElement(children: .ignore)
            .accessibilityLabel("Quick actions. \(summary)")
        }
    }

    @ViewBuilder
    private var inlineStatusBanner: some View {
        if let status = MenuBarPresentation.inlineStatus(
            lastError: model.lastError,
            lastActionMessage: model.lastActionMessage,
            lastQuickActionMessage: model.lastQuickActionMessage
        ) {
            MacroidStatusBanner(text: status.text, isError: status.isError)
        }
    }

    private var fileHistorySection: some View {
        MacroidGroup("File activity") {
            Button("Clear") {
                model.clearFileHistory()
            }
            .buttonStyle(.macroidLink)
            .disabled(model.fileHistory.isEmpty)
            .accessibilityLabel("Clear file activity")
        } content: {
            if model.fileHistory.isEmpty {
                MacroidRow(title: "Nothing yet", subtitle: "Sent and received files appear here.")
            } else {
                ForEach(model.fileHistory.prefix(8)) { entry in
                    if entry.id != model.fileHistory.first?.id {
                        MacroidDivider()
                    }
                    MacroidRow(
                        symbol: fileHistorySymbol(entry.kind),
                        title: entry.summary,
                        subtitle: TransferFormatting.stableTimestamp(entry.recordedAt)
                    )
                }
            }
        }
    }

    private func fileHistorySymbol(_ kind: FileTransferHistoryEntry.Kind) -> String {
        switch kind {
        case .received: return "arrow.down.circle"
        case .sent, .delivered: return "arrow.up.circle"
        case .declined, .cancelled, .failed: return "xmark.circle"
        }
    }

    private var historySection: some View {
        MacroidGroup("Recent") {
            Button("Clear") {
                model.clearHistory()
            }
            .buttonStyle(.macroidLink)
            .disabled(model.history.isEmpty)
            .accessibilityLabel("Clear clipboard history")
        } content: {
            if model.history.isEmpty {
                MacroidEmptyState(
                    symbol: "doc.on.clipboard",
                    title: "No recent clips",
                    message: "Synced items appear here. Sensitive clips are omitted."
                )
            } else {
                ForEach(model.history.prefix(8)) { entry in
                    if entry.id != model.history.first?.id {
                        MacroidDivider()
                    }
                    Button {
                        model.copyHistoryItem(entry)
                    } label: {
                        HStack(alignment: .center, spacing: 10) {
                            Image(systemName: historySymbol(for: entry))
                                .foregroundStyle(MacroidTheme.secondaryText)
                                .frame(width: 18)
                            VStack(alignment: .leading, spacing: 2) {
                                Text(entry.preview)
                                    .font(.system(size: 13))
                                    .lineLimit(2)
                                    .multilineTextAlignment(.leading)
                                Text(entry.recordedAt, style: .relative)
                                    .font(.system(size: 11))
                                    .foregroundStyle(MacroidTheme.secondaryText)
                            }
                            Spacer(minLength: 0)
                        }
                        .padding(.vertical, 8)
                        .padding(.horizontal, MacroidTheme.cardPadding)
                        .contentShape(Rectangle())
                    }
                    .buttonStyle(.plain)
                    .accessibilityLabel("Copy \(entry.preview)")
                }
            }
        }
    }

    private func historySymbol(for entry: ClipboardHistoryEntry) -> String {
        entry.direction == .remote ? "arrow.down.left" : "arrow.up.right"
    }

    private var footer: some View {
        HStack {
            if !MenuBarPresentation.pairingIsPrimaryAction(hasPairedPeer: model.activePeer != nil) {
                Button("Pair New Device…") {
                    beginPairing()
                }
                .buttonStyle(.macroidLink)
            }
            Spacer()
            Button("Quit") {
                NSApplication.shared.terminate(nil)
            }
            .buttonStyle(.macroidLink)
            .keyboardShortcut("q", modifiers: [.command])
        }
        .padding(.top, 2)
    }

    private func beginPairing() {
        NSApp.activate(ignoringOtherApps: true)
        openWindow(id: AppWindowID.pairing)
        Task { await model.beginPairing() }
    }

    private func beginFileExplorer() {
        NSApp.activate(ignoringOtherApps: true)
        openWindow(id: AppWindowID.files)
        Task { await model.refreshPhoneFiles() }
    }
}

struct StatusPill: View {
    let status: SyncStatus

    var body: some View {
        HStack(spacing: 5) {
            Circle()
                .fill(color)
                .frame(width: 6, height: 6)
            Text(status.title)
                .font(.system(size: 11, weight: .medium))
                .lineLimit(1)
        }
        .padding(.horizontal, 8)
        .padding(.vertical, 4)
        .background(color.opacity(0.12), in: Capsule())
        .accessibilityElement(children: .ignore)
        .accessibilityLabel("Status \(status.title). \(status.detail)")
    }

    private var color: Color {
        switch status {
        case .connected: return MacroidTheme.success
        case .waiting: return MacroidTheme.warning
        case .paused: return MacroidTheme.secondaryText
        case .tailscaleOffline: return MacroidTheme.danger
        }
    }
}
