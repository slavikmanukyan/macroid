import AppKit
import MacroidProtocol
import SwiftUI

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 10) {
                headerBar
                statusHeaderCard
                if model.pairedPeers.isEmpty {
                    onboardingCard
                }
                controlsCard
                mediaProgressRow
                fileDropSection
                quickActionsSummary
                inlineStatusBanner
                historySection
                footer
            }
            .padding(12)
        }
        .frame(width: 340)
        .frame(maxHeight: 520)
        .task {
            await model.start()
        }
    }

    private var headerBar: some View {
        HStack(alignment: .center) {
            Text("Macroid")
                .font(.headline)
            Spacer()
            SettingsLink {
                Image(systemName: "gearshape")
            }
            .buttonStyle(.borderless)
            .help("Settings")
            .accessibilityLabel("Settings")
            .keyboardShortcut(",", modifiers: .command)
        }
    }

    private var onboardingCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Connect your Android phone")
                .font(.subheadline.weight(.semibold))
            VStack(alignment: .leading, spacing: 6) {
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
            .accessibilityHint("Opens the pairing window with a QR code")
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .accessibilityElement(children: .contain)
    }

    private func onboardingStep(_ number: Int, _ text: String) -> some View {
        HStack(alignment: .top, spacing: 8) {
            Text("\(number).")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
                .frame(width: 16, alignment: .trailing)
            Text(text)
                .font(.caption)
                .fixedSize(horizontal: false, vertical: true)
        }
    }

    private var statusHeaderCard: some View {
        VStack(alignment: .leading, spacing: 8) {
            StatusBadge(status: model.status)
            peerSummary
            Text(model.tailscaleStatusLine)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
                .textSelection(.enabled)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary.opacity(0.45), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        .accessibilityElement(children: .contain)
    }

    private var peerSummary: some View {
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
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var controlsCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            Toggle(isOn: Binding(
                get: { model.autoSync },
                set: { model.setAutoSync($0) }
            )) {
                Text("Auto-sync clipboard")
            }
            .toggleStyle(.switch)
            .accessibilityHint("Turns automatic clipboard sync on or off")

            if !model.pairedPeers.isEmpty {
                primaryActions
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary.opacity(0.28), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
    }

    private var primaryActions: some View {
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
    }

    @ViewBuilder
    private var mediaProgressRow: some View {
        if let progress = model.mediaProgress {
            VStack(alignment: .leading, spacing: 6) {
                Text(model.mediaTransferLabel ?? "Transferring media")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                ProgressView(value: progress)
                Button("Cancel Transfer") {
                    model.cancelMediaTransfer()
                }
                .buttonStyle(.borderless)
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.quaternary.opacity(0.28), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
        }
    }

    private var fileDropSection: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let pending = model.pendingFileDrop {
                VStack(alignment: .leading, spacing: 6) {
                    Text("Incoming file")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    Text(pending.sanitizedFilename)
                        .font(.body.weight(.medium))
                    Text("\(pending.offer.byteLength) bytes from \(pending.senderName)")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                    HStack {
                        Button("Accept") {
                            Task { await model.acceptIncomingFileDrop() }
                        }
                        Button("Decline") {
                            Task { await model.declineIncomingFileDrop() }
                        }
                    }
                }
                .padding(8)
                .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
            }

            if let progress = model.fileDropProgress {
                VStack(alignment: .leading, spacing: 4) {
                    Text(progress.direction == .inbound ? "Receiving \(progress.filename)" : "Sending \(progress.filename)")
                        .font(.caption)
                    ProgressView(value: progress.fraction)
                    Text("\(progress.bytesTransferred) / \(progress.byteLength) bytes")
                        .font(.caption2)
                        .foregroundStyle(.secondary)
                    Button("Cancel Transfer") {
                        Task { await model.cancelFileDrop() }
                    }
                    .buttonStyle(.borderless)
                }
            }

            if let name = model.lastReceivedFileName {
                Text("Saved \(name) to Downloads")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    @ViewBuilder
    private var quickActionsSummary: some View {
        let granted = QuickAction.allCases.filter { model.isActionAllowed($0) }
        if let summary = MenuBarPresentation.quickActionsSummary(grantedDisplayNames: granted.map(\.displayName)) {
            Text(summary)
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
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
            Text(status.text)
                .font(.caption)
                .foregroundStyle(status.isError ? Color.red : Color.secondary)
                .fixedSize(horizontal: false, vertical: true)
                .padding(.horizontal, 8)
                .padding(.vertical, 6)
                .frame(maxWidth: .infinity, alignment: .leading)
                .background(
                    (status.isError ? Color.red : Color.secondary).opacity(0.08),
                    in: RoundedRectangle(cornerRadius: 8, style: .continuous)
                )
                .accessibilityLabel(status.isError ? "Error. \(status.text)" : status.text)
        }
    }

    private var historySection: some View {
        VStack(alignment: .leading, spacing: 8) {
            HStack {
                Text("Recent")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                Spacer()
                Button("Clear") {
                    model.clearHistory()
                }
                .buttonStyle(.borderless)
                .disabled(model.history.isEmpty)
                .accessibilityLabel("Clear clipboard history")
            }

            if model.history.isEmpty {
                HStack(alignment: .top, spacing: 8) {
                    Image(systemName: "doc.on.clipboard")
                        .foregroundStyle(.secondary)
                        .accessibilityHidden(true)
                    Text("Synced items appear here. Sensitive clips are omitted.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                        .fixedSize(horizontal: false, vertical: true)
                }
            } else {
                LazyVStack(alignment: .leading, spacing: 4) {
                    ForEach(model.history.prefix(8)) { entry in
                        Button {
                            model.copyHistoryItem(entry)
                        } label: {
                            HStack(alignment: .top, spacing: 8) {
                                Image(systemName: entry.direction == .remote ? "arrow.down.left" : "arrow.up.right")
                                    .foregroundStyle(.secondary)
                                    .frame(width: 14)
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(entry.preview)
                                        .lineLimit(2)
                                        .multilineTextAlignment(.leading)
                                    Text(entry.recordedAt, style: .relative)
                                        .font(.caption2)
                                        .foregroundStyle(.secondary)
                                }
                                Spacer(minLength: 0)
                            }
                            .padding(.vertical, 4)
                            .contentShape(Rectangle())
                        }
                        .buttonStyle(.plain)
                        .accessibilityLabel("Copy \(entry.preview)")
                    }
                }
            }
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary.opacity(0.28), in: RoundedRectangle(cornerRadius: 10, style: .continuous))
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
            .keyboardShortcut("q", modifiers: [.command])
        }
    }

    private func beginPairing() {
        NSApp.activate(ignoringOtherApps: true)
        openWindow(id: AppWindowID.pairing)
        Task { await model.beginPairing() }
    }
}

struct StatusBadge: View {
    let status: SyncStatus

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: status.badgeSymbol)
                .foregroundStyle(color)
            VStack(alignment: .leading, spacing: 2) {
                Text(status.title)
                    .font(.subheadline.weight(.semibold))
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
