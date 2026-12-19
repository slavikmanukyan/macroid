import AppKit
import MacroidProtocol
import SwiftUI

struct MenuBarView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.openWindow) private var openWindow

    var body: some View {
        VStack(alignment: .leading, spacing: 14) {
            header
            StatusBadge(status: model.status)
            if model.pairedPeers.isEmpty {
                onboardingCard
            } else {
                peerRow
            }
            syncToggle
            mediaProgressRow
            actionRow
            fileDropSection
            quickActionsSection
            Divider()
            historySection
            Divider()
            footer
        }
        .padding(14)
        .frame(width: 340)
        .task {
            await model.start()
        }
    }

    private var header: some View {
        HStack(alignment: .firstTextBaseline) {
            VStack(alignment: .leading, spacing: 2) {
                Text("Macroid")
                    .font(.headline)
                Text("Clipboard and file drop over Tailscale")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Spacer()
            SettingsLink {
                Image(systemName: "gearshape")
            }
            .buttonStyle(.borderless)
            .help("Settings")
            .accessibilityLabel("Settings")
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
                NSApp.activate(ignoringOtherApps: true)
                openWindow(id: AppWindowID.pairing)
                Task { await model.beginPairing() }
            } label: {
                Label("Pair a Phone…", systemImage: "qrcode")
                    .frame(maxWidth: .infinity)
            }
            .buttonStyle(.borderedProminent)
            .accessibilityHint("Opens the pairing window with a QR code")
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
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

    private var peerRow: some View {
        VStack(alignment: .leading, spacing: 4) {
            Text("Active peer")
                .font(.caption)
                .foregroundStyle(.secondary)
            if let peer = model.activePeer {
                Text(peer.deviceName)
                    .font(.body.weight(.medium))
                Text(peer.displayHost)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .textSelection(.enabled)
            } else {
                Text("No phone paired")
                    .foregroundStyle(.secondary)
            }
        }
        .accessibilityElement(children: .combine)
    }

    private var syncToggle: some View {
        Toggle(isOn: Binding(
            get: { model.autoSync },
            set: { model.setAutoSync($0) }
        )) {
            Text("Sync")
        }
        .toggleStyle(.switch)
        .accessibilityHint("Turns automatic clipboard sync on or off")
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
        }
    }

    private var actionRow: some View {
        VStack(spacing: 8) {
            if !model.pairedPeers.isEmpty {
                Button {
                    Task { await model.pushClipboardNow() }
                } label: {
                    Label("Push Clipboard Now", systemImage: "arrow.up.doc")
                        .frame(maxWidth: .infinity)
                }
                .keyboardShortcut("p", modifiers: [.command])
                .disabled(model.status == .tailscaleOffline)

                Button {
                    NSApp.activate(ignoringOtherApps: true)
                    openWindow(id: AppWindowID.pairing)
                    Task { await model.beginPairing() }
                } label: {
                    Label("Pair New Device…", systemImage: "qrcode")
                        .frame(maxWidth: .infinity)
                }

                Button {
                    model.chooseAndSendFile()
                } label: {
                    Label("Send File…", systemImage: "arrow.up.doc.fill")
                        .frame(maxWidth: .infinity)
                }
                .disabled(model.status == .tailscaleOffline || model.activePeer == nil)
            }
        }
        .buttonStyle(.bordered)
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

    private var quickActionsSection: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Quick Actions")
                .font(.caption)
                .foregroundStyle(.secondary)
            let granted = QuickAction.allCases.filter { model.isActionAllowed($0) }
            if granted.isEmpty {
                Text("All remote actions are denied. Allow them in Settings.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                Text(granted.map(\.displayName).joined(separator: " · "))
                    .font(.caption)
                    .fixedSize(horizontal: false, vertical: true)
            }
            if let message = model.lastQuickActionMessage {
                Text(message)
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .accessibilityElement(children: .combine)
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
                Text("Synced items appear here. Sensitive clips are omitted.")
                    .font(.caption)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            } else {
                ScrollView {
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
                .frame(maxHeight: 180)
            }

            if let message = model.lastActionMessage {
                Text(message)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            if let error = model.lastError {
                Text(error)
                    .font(.caption)
                    .foregroundStyle(.red)
            }
        }
    }

    private var footer: some View {
        HStack {
            Text(model.tailscaleStatusLine)
                .font(.caption2)
                .foregroundStyle(.secondary)
                .lineLimit(1)
            Spacer()
            Button("Quit") {
                NSApplication.shared.terminate(nil)
            }
            .keyboardShortcut("q", modifiers: [.command])
        }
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
        .padding(10)
        .background(color.opacity(0.12), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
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
