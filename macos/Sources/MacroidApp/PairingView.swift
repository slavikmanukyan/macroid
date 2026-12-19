import SwiftUI

struct PairingView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismissWindow) private var dismissWindow

    var body: some View {
        VStack(spacing: 16) {
            if let deviceName = model.justPairedDeviceName {
                successBody(deviceName)
            } else {
                pairingChrome
            }
        }
        .padding(24)
        .frame(width: 420)
        .task {
            await model.start()
            if model.pairingSession == nil, model.justPairedDeviceName == nil {
                await model.beginPairing()
            }
        }
        .task(id: model.justPairedDeviceName) {
            guard model.justPairedDeviceName != nil else { return }
            try? await Task.sleep(for: .seconds(2))
            guard !Task.isCancelled, model.justPairedDeviceName != nil else { return }
            model.acknowledgePairingSuccess()
            closePairingWindow()
        }
    }

    private var pairingChrome: some View {
        VStack(spacing: 16) {
            Text("Pair a Phone")
                .font(.title2.weight(.semibold))

            Text("Scan this QR code with Macroid on Android, or paste the pairing link on the phone.")
                .font(.callout)
                .foregroundStyle(.secondary)
                .multilineTextAlignment(.center)
                .fixedSize(horizontal: false, vertical: true)

            if let session = model.pairingSession {
                pairingBody(session)
            } else if let error = model.lastError {
                Text(error)
                    .font(.callout)
                    .foregroundStyle(.red)
                    .multilineTextAlignment(.center)
                    .padding(.vertical, 40)
            } else if let message = model.lastActionMessage {
                Text(message)
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .padding(.vertical, 40)
            } else {
                ProgressView("Preparing pairing code…")
                    .padding(.vertical, 40)
            }

            pairingActions
        }
    }

    private func successBody(_ deviceName: String) -> some View {
        VStack(spacing: 12) {
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 48))
                .foregroundStyle(.green)
                .accessibilityHidden(true)
            Text("Paired with \(deviceName)")
                .font(.title3.weight(.semibold))
                .multilineTextAlignment(.center)
            Text("This window will close automatically.")
                .font(.callout)
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 48)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Paired with \(deviceName)")
    }

    @ViewBuilder
    private func pairingBody(_ session: PairingSession) -> some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let remaining = session.remainingSeconds(at: context.date)
            let expired = model.pairingSessionExpired || session.isExpired(at: context.date)

            VStack(spacing: 12) {
                QRCodeView(payload: session.uri, dimension: 240)
                    .opacity(expired ? 0.35 : 1)

                Text(session.code)
                    .font(.system(size: 36, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .textSelection(.enabled)
                    .accessibilityLabel("Pairing code \(session.code)")

                HStack(spacing: 6) {
                    Image(systemName: expired ? "exclamationmark.circle" : "timer")
                    Text(expired ? "Code expired" : "Expires in \(PairingSupport.countdownLabel(remainingSeconds: remaining))")
                        .monospacedDigit()
                }
                .font(.callout)
                .foregroundStyle(expired ? Color.red : Color.secondary)
                .accessibilityLabel(expired ? "Pairing code expired" : "Pairing code expires in \(remaining) seconds")

                DisclosureGroup("Manual details") {
                    VStack(spacing: 4) {
                        labeledValue("Host", session.host)
                        labeledValue("Port", String(session.port))
                        labeledValue("Device", session.deviceName)
                    }
                    .font(.caption)
                    .padding(.top, 4)
                }

                if !session.hostIsMagicDNS {
                    magicDNSWarning(session)
                }
            }
        }
    }

    private var pairingActions: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let expired = model.pairingSession != nil
                && (model.pairingSessionExpired || model.pairingSession?.isExpired(at: context.date) == true)
            HStack {
                if expired {
                    Button("Regenerate Code") {
                        Task { await model.regeneratePairingCode() }
                    }
                    .buttonStyle(.borderedProminent)
                    .disabled(model.isBusy)
                    .keyboardShortcut("r", modifiers: [.command])
                } else {
                    Button("Regenerate Code") {
                        Task { await model.regeneratePairingCode() }
                    }
                    .disabled(model.isBusy)
                    .keyboardShortcut("r", modifiers: [.command])
                }

                Spacer()

                Button("Done") {
                    model.cancelPairing()
                    closePairingWindow()
                }
                .keyboardShortcut(.cancelAction)
            }
        }
    }

    private func magicDNSWarning(_ session: PairingSession) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("Use MagicDNS", systemImage: "network")
                .font(.subheadline.weight(.medium))
            Text("This Mac is advertising \(session.host). Enable MagicDNS so the phone can dial a *.ts.net name.")
                .font(.caption)
                .foregroundStyle(.orange)
                .fixedSize(horizontal: false, vertical: true)
        }
        .padding(10)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.quaternary.opacity(0.5), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
    }

    private func labeledValue(_ title: String, _ value: String) -> some View {
        HStack {
            Text(title)
                .foregroundStyle(.secondary)
            Spacer()
            Text(value)
                .textSelection(.enabled)
        }
    }

    private func closePairingWindow() {
        dismissWindow(id: AppWindowID.pairing)
    }
}
