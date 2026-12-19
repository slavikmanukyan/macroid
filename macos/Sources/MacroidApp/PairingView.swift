import AppKit
import SwiftUI

struct PairingView: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        VStack(spacing: 16) {
            Text("Pair a Device")
                .font(.title2.weight(.semibold))

            Text("Scan the QR code with Macroid on Android, or type the MagicDNS name and 6-digit code.")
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

            magicDNSHint

            HStack {
                Button("Regenerate Code") {
                    Task { await model.regeneratePairingCode() }
                }
                .disabled(model.isBusy)
                .keyboardShortcut("r", modifiers: [.command])

                Spacer()

                Button("Done") {
                    model.cancelPairing()
                    NSApp.keyWindow?.close()
                }
                .keyboardShortcut(.cancelAction)
            }
        }
        .padding(24)
        .frame(width: 420)
        .task {
            await model.start()
            if model.pairingSession == nil {
                await model.beginPairing()
            }
        }
    }

    @ViewBuilder
    private func pairingBody(_ session: PairingSession) -> some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let remaining = session.remainingSeconds(at: context.date)
            let expired = session.isExpired(at: context.date)

            VStack(spacing: 12) {
                Text(session.code)
                    .font(.system(size: 40, weight: .semibold, design: .rounded))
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

                QRCodeView(payload: session.uri)
                    .opacity(expired ? 0.35 : 1)

                VStack(spacing: 4) {
                    labeledValue("Host", session.host)
                    labeledValue("Port", String(session.port))
                    labeledValue("Device", session.deviceName)
                }
                .font(.caption)
            }
        }
    }

    private var magicDNSHint: some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("Use MagicDNS", systemImage: "network")
                .font(.subheadline.weight(.medium))
            Text("Android cleartext pairing requires a MagicDNS name ending in .ts.net, for example my-mac.tailnet.ts.net. Keep Tailscale connected on both devices.")
                .font(.caption)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            if let session = model.pairingSession, !session.hostIsMagicDNS {
                Text("This Mac is advertising \(session.host). Enable MagicDNS so the phone can dial a *.ts.net name.")
                    .font(.caption)
                    .foregroundStyle(.orange)
                    .fixedSize(horizontal: false, vertical: true)
            }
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
}
