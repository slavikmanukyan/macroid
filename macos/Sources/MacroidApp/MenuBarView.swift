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
                statusHeaderCard
                screenPermissionBanner
                terminalStatusBanner
                if model.pairedPeers.isEmpty {
                    onboardingCard
                }
                TransferSection()
                controlsCard
                quickActionsSummary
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
        .task {
            await model.start()
        }
    }

    private var headerBar: some View {
        HStack(alignment: .center, spacing: 10) {
            Image(systemName: model.menuBarSymbol)
                .font(.title3)
                .foregroundStyle(.tint)
                .symbolRenderingMode(.hierarchical)
                .frame(width: 28, height: 28)
                .background(Color.accentColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 1) {
                Text("Macroid")
                    .font(.headline)
                Text(headerSubtitle)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
            }
            Spacer(minLength: 8)
            SettingsLink {
                Image(systemName: "gearshape")
                    .font(.body.weight(.medium))
                    .frame(width: 28, height: 28)
                    .contentShape(Rectangle())
            }
            .buttonStyle(.borderless)
            .help("Settings")
            .accessibilityLabel("Settings")
            .keyboardShortcut(",", modifiers: .command)
        }
    }

    private var headerSubtitle: String {
        model.status.title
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
                .buttonStyle(.borderedProminent)
                .controlSize(.large)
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
                .background(Color.accentColor, in: Circle())
            Text(text)
                .font(.caption)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var statusHeaderCard: some View {
        MacroidCard {
            VStack(alignment: .leading, spacing: 10) {
                StatusBadge(status: model.status)
                Divider()
                peerSummary
                Label(model.tailscaleStatusLine, systemImage: "network")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .lineLimit(1)
                    .textSelection(.enabled)
                    .labelStyle(.titleAndIcon)
            }
        }
        .accessibilityElement(children: .contain)
    }

    private var peerSummary: some View {
        HStack(alignment: .center, spacing: 10) {
            Image(systemName: model.activePeer == nil ? "iphone.slash" : "iphone")
                .font(.body)
                .foregroundStyle(.secondary)
                .frame(width: 20)
                .accessibilityHidden(true)
            VStack(alignment: .leading, spacing: 2) {
                if let peer = model.activePeer {
                    Text(peer.deviceName)
                        .font(.subheadline.weight(.medium))
                    Text(peer.displayHost)
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .textSelection(.enabled)
                } else {
                    Text("No phone paired")
                        .font(.subheadline.weight(.medium))
                    Text("Pair a phone to start clipboard sync.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                }
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
    }

    @ViewBuilder
    private var screenPermissionBanner: some View {
        if model.allowScreenControl && !model.accessibilityGranted {
            VStack(alignment: .leading, spacing: 8) {
                Text("Accessibility required")
                    .font(.subheadline.weight(.semibold))
                Text(ScreenControlPermissionCopy.missing)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Grant Accessibility…") {
                    model.requestAccessibilityPermission()
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.red.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityElement(children: .contain)
        } else if model.screenControlActive {
            VStack(alignment: .leading, spacing: 8) {
                Text("Phone is controlling this Mac")
                    .font(.subheadline.weight(.semibold))
                Text(ScreenControlPermissionCopy.active)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Stop control") {
                    model.stopScreenControlFromHost()
                }
                .buttonStyle(.borderedProminent)
                Button("Stop viewing") {
                    model.stopScreenViewFromHost()
                }
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityElement(children: .contain)
        } else if model.allowScreenView && !model.screenRecordingGranted {
            VStack(alignment: .leading, spacing: 8) {
                Text("Screen Recording required")
                    .font(.subheadline.weight(.semibold))
                Text(ScreenCapturePermissionCopy.missing)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Grant Screen Recording…") {
                    model.requestScreenRecordingPermission()
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.red.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityElement(children: .contain)
        } else if model.screenStreamActive {
            VStack(alignment: .leading, spacing: 8) {
                Text("Phone is viewing this Mac")
                    .font(.subheadline.weight(.semibold))
                Text(ScreenCapturePermissionCopy.streaming)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Stop viewing") {
                    model.stopScreenViewFromHost()
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityElement(children: .contain)
        }
    }

    @ViewBuilder
    private var terminalStatusBanner: some View {
        if model.terminalCommandRunning {
            VStack(alignment: .leading, spacing: 8) {
                Text("Phone is running a command")
                    .font(.subheadline.weight(.semibold))
                Text(TerminalPermissionCopy.running)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
                if let command = model.terminalCommandText, !command.isEmpty {
                    Text(command)
                        .font(.caption.monospaced())
                        .textSelection(.enabled)
                        .fixedSize(horizontal: false, vertical: true)
                }
                Button("Stop") {
                    model.stopTerminalFromHost()
                }
                .buttonStyle(.borderedProminent)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
            .accessibilityElement(children: .contain)
        }
    }

    private var controlsCard: some View {
        MacroidCard {
            VStack(alignment: .leading, spacing: 12) {
                Toggle(isOn: Binding(
                    get: { model.autoSync },
                    set: { model.setAutoSync($0) }
                )) {
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Auto-sync clipboard")
                            .font(.subheadline.weight(.medium))
                        Text("Keep the Mac and phone clipboards in step.")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                }
                .toggleStyle(.switch)
                .accessibilityHint("Turns automatic clipboard sync on or off")

                if !model.pairedPeers.isEmpty {
                    primaryActions
                }
            }
        }
    }

    private var primaryActions: some View {
        VStack(spacing: 8) {
            HStack(spacing: 8) {
                Button {
                    Task { await model.pushClipboardNow() }
                } label: {
                    Label("Push Clipboard", systemImage: "doc.on.clipboard")
                        .frame(maxWidth: .infinity)
                }
                .keyboardShortcut("p", modifiers: [.command])
                .disabled(model.status == .tailscaleOffline)

                Button {
                    model.chooseAndSendFile()
                } label: {
                    Label("Send File…", systemImage: "square.and.arrow.up")
                        .frame(maxWidth: .infinity)
                }
                .disabled(model.status == .tailscaleOffline || model.activePeer == nil)
            }
            .buttonStyle(.bordered)

            Button {
                beginFileExplorer()
            } label: {
                Label("Phone Files…", systemImage: "folder")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.bordered)
            .disabled(model.activePeer == nil)
            .accessibilityHint("Opens the phone file explorer")
        }
        .buttonStyle(.bordered)
        .controlSize(.regular)
    }

    @ViewBuilder
    private var quickActionsSummary: some View {
        let granted = QuickAction.allCases.filter { model.isActionAllowed($0) }
        if let summary = MenuBarPresentation.quickActionsSummary(grantedDisplayNames: granted.map(\.displayName)) {
            HStack(alignment: .top, spacing: 8) {
                Image(systemName: "bolt.fill")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .accessibilityHidden(true)
                Text(summary)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .padding(.horizontal, 4)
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
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("File activity")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Spacer()
                Button("Clear") {
                    model.clearFileHistory()
                }
                .buttonStyle(.borderless)
                .disabled(model.fileHistory.isEmpty)
                .accessibilityLabel("Clear file activity")
            }
            if model.fileHistory.isEmpty {
                Text("Sent and received files appear here.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else {
                ForEach(model.fileHistory.prefix(8)) { entry in
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: fileHistorySymbol(entry.kind))
                            .foregroundStyle(.secondary)
                            .frame(width: 14)
                        VStack(alignment: .leading, spacing: 2) {
                            Text(entry.summary)
                                .lineLimit(2)
                            Text(TransferFormatting.stableTimestamp(entry.recordedAt))
                                .font(.caption2)
                                .foregroundStyle(.secondary)
                        }
                        Spacer(minLength: 0)
                    }
                }
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary.opacity(0.28), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private func fileHistorySymbol(_ kind: FileTransferHistoryEntry.Kind) -> String {
        switch kind {
        case .received: return "arrow.down.circle"
        case .sent, .delivered: return "arrow.up.circle"
        case .declined, .cancelled, .failed: return "xmark.circle"
        }
    }

    private var historySection: some View {
        MacroidCard {
            VStack(alignment: .leading, spacing: 10) {
                MacroidSectionHeader("Recent") {
                    Button("Clear") {
                        model.clearHistory()
                    }
                    .buttonStyle(.borderless)
                    .font(.caption)
                    .disabled(model.history.isEmpty)
                    .accessibilityLabel("Clear clipboard history")
                }

                if model.history.isEmpty {
                    MacroidEmptyState(
                        symbol: "doc.on.clipboard",
                        title: "No recent clips",
                        message: "Synced items appear here. Sensitive clips are omitted."
                    )
                } else {
                    LazyVStack(alignment: .leading, spacing: 2) {
                        ForEach(model.history.prefix(8)) { entry in
                            Button {
                                model.copyHistoryItem(entry)
                            } label: {
                                HStack(alignment: .top, spacing: 10) {
                                    Image(systemName: historySymbol(for: entry))
                                        .foregroundStyle(.secondary)
                                        .frame(width: 16)
                                        .padding(.top, 2)
                                    VStack(alignment: .leading, spacing: 2) {
                                        Text(entry.preview)
                                            .font(.callout)
                                            .lineLimit(2)
                                            .multilineTextAlignment(.leading)
                                        Text(entry.recordedAt, style: .relative)
                                            .font(.caption2)
                                            .foregroundStyle(.secondary)
                                    }
                                    Spacer(minLength: 0)
                                }
                                .padding(.vertical, 6)
                                .padding(.horizontal, 4)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .accessibilityLabel("Copy \(entry.preview)")
                        }
                    }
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
                .buttonStyle(.borderless)
                .font(.caption)
            }
            Spacer()
            Button("Quit") {
                NSApplication.shared.terminate(nil)
            }
            .buttonStyle(.borderless)
            .font(.caption)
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

struct StatusBadge: View {
    let status: SyncStatus

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: status.badgeSymbol)
                .font(.title3)
                .foregroundStyle(color)
                .symbolRenderingMode(.hierarchical)
                .frame(width: 22)
            VStack(alignment: .leading, spacing: 2) {
                Text(status.title)
                    .font(.headline)
                Text(status.detail)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            Spacer(minLength: 0)
        }
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Status \(status.title). \(status.detail)")
    }

    private var color: Color {
        switch status {
        case .connected: return .green
        case .waiting: return .orange
        case .paused: return .secondary
        case .tailscaleOffline: return .red
        }
    }
}
