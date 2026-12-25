import SwiftUI

struct PairingView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.dismissWindow) private var dismissWindow

    var body: some View {
        ScrollView {
            VStack(spacing: 20) {
                if let deviceName = model.justPairedDeviceName {
                    successBody(deviceName)
                } else {
                    pairingChrome
                }
            }
            .padding(28)
            .frame(width: MacroidTheme.pairingWidth)
        }
        .frame(width: MacroidTheme.pairingWidth)
        .frame(maxHeight: 680)
        .background(MacroidTheme.background)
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
        VStack(spacing: 18) {
            VStack(spacing: 8) {
                Image(systemName: "qrcode.viewfinder")
                    .font(.system(size: 18, weight: .semibold))
                    .foregroundStyle(.white)
                    .frame(width: 36, height: 36)
                    .background(MacroidTheme.accent, in: RoundedRectangle(cornerRadius: 9, style: .continuous))
                    .accessibilityHidden(true)
                Text("Pair a Phone")
                    .font(.title2.weight(.semibold))
                Text("Scan this QR code with Macroid on Android, or paste the pairing link on the phone.")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .multilineTextAlignment(.center)
                    .fixedSize(horizontal: false, vertical: true)
            }

            if let session = model.pairingSession {
                pairingBody(session)
            } else if let notice = model.pairingNotice {
                pairingLockoutBanner(notice)
            } else if let error = model.lastError {
                MacroidStatusBanner(text: error, isError: true)
                    .padding(.vertical, 24)
            } else if let message = model.lastActionMessage {
                MacroidEmptyState(
                    symbol: "iphone",
                    title: "Pairing",
                    message: message
                )
                .padding(.vertical, 24)
            } else {
                VStack(spacing: 12) {
                    ProgressView()
                    Text("Preparing pairing code…")
                        .font(.callout)
                        .foregroundStyle(.secondary)
                }
                .padding(.vertical, 48)
            }

            pairingActions
        }
    }

    private func successBody(_ deviceName: String) -> some View {
        VStack(spacing: 14) {
            Image(systemName: "checkmark.circle.fill")
                .font(.system(size: 52))
                .foregroundStyle(.green)
                .symbolRenderingMode(.hierarchical)
                .accessibilityHidden(true)
            Text("Paired with \(deviceName)")
                .font(.title3.weight(.semibold))
                .multilineTextAlignment(.center)
            Text("This window will close automatically.")
                .font(.callout)
                .foregroundStyle(.secondary)
        }
        .padding(.vertical, 56)
        .frame(maxWidth: .infinity)
        .accessibilityElement(children: .combine)
        .accessibilityLabel("Paired with \(deviceName)")
    }

    @ViewBuilder
    private func pairingBody(_ session: PairingSession) -> some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let remaining = session.remainingSeconds(at: context.date)
            let lockoutRemaining = model.pairingLockoutUntil
                .map { max(0, Int(ceil($0.timeIntervalSince(context.date)))) } ?? 0
            let lockedOut = lockoutRemaining > 0
            let expired = lockedOut || model.pairingSessionExpired || session.isExpired(at: context.date)

            VStack(spacing: 14) {
                if let notice = model.pairingNotice {
                    MacroidStatusBanner(text: notice, isError: true)
                }

                QRCodeView(payload: session.uri, dimension: 248)
                    .opacity(expired ? 0.35 : 1)

                Text(session.code)
                    .font(.system(size: 40, weight: .semibold, design: .rounded))
                    .monospacedDigit()
                    .tracking(6)
                    .textSelection(.enabled)
                    .padding(.horizontal, 18)
                    .padding(.vertical, 8)
                    .background(MacroidTheme.cardFill, in: RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous))
                    .overlay {
                        RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
                            .strokeBorder(MacroidTheme.cardStroke)
                    }
                    .accessibilityLabel("Pairing code \(session.code)")

                HStack(spacing: 6) {
                    Image(systemName: lockedOut ? "lock.fill" : (expired ? "exclamationmark.circle.fill" : "timer"))
                    Text(
                        lockedOut
                            ? "Locked for \(PairingSupport.countdownLabel(remainingSeconds: lockoutRemaining))"
                            : (expired ? "Code expired" : "Expires in \(PairingSupport.countdownLabel(remainingSeconds: remaining))")
                    )
                    .monospacedDigit()
                }
                .font(.callout.weight(.medium))
                .foregroundStyle(expired ? Color.red : Color.secondary)
                .padding(.horizontal, 10)
                .padding(.vertical, 6)
                .background(
                    (expired ? MacroidTheme.errorFill : MacroidTheme.cardFill),
                    in: Capsule()
                )
                .accessibilityLabel(
                    lockedOut
                        ? "Pairing locked for \(lockoutRemaining) seconds"
                        : (expired ? "Pairing code expired" : "Pairing code expires in \(remaining) seconds")
                )

                DisclosureGroup("Manual details") {
                    VStack(spacing: 6) {
                        labeledValue("Host", session.host)
                        labeledValue("Port", String(session.port))
                        labeledValue("Device", session.deviceName)
                    }
                    .font(.caption)
                    .padding(.top, 6)
                }
                .font(.subheadline)

                if !session.hostIsMagicDNS {
                    magicDNSWarning(session)
                }
            }
        }
    }

    @ViewBuilder
    private func pairingLockoutBanner(_ notice: String) -> some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let lockoutRemaining = model.pairingLockoutUntil
                .map { max(0, Int(ceil($0.timeIntervalSince(context.date)))) } ?? 0
            VStack(spacing: 12) {
                MacroidStatusBanner(text: notice, isError: true)
                if lockoutRemaining > 0 {
                    HStack(spacing: 6) {
                        Image(systemName: "lock.fill")
                        Text("Locked for \(PairingSupport.countdownLabel(remainingSeconds: lockoutRemaining))")
                            .monospacedDigit()
                    }
                    .font(.callout.weight(.medium))
                    .foregroundStyle(Color.red)
                    .padding(.horizontal, 10)
                    .padding(.vertical, 6)
                    .background(MacroidTheme.errorFill, in: Capsule())
                }
            }
            .padding(.vertical, 24)
        }
    }

    private var pairingActions: some View {
        TimelineView(.periodic(from: .now, by: 1)) { context in
            let lockedOut = (model.pairingLockoutUntil?.timeIntervalSince(context.date) ?? 0) > 0
            let expired = model.pairingSession != nil
                && (lockedOut || model.pairingSessionExpired || model.pairingSession?.isExpired(at: context.date) == true)
            HStack {
                if expired && !lockedOut {
                    Button("Regenerate Code") {
                        Task { await model.regeneratePairingCode() }
                    }
                    .buttonStyle(.macroidPrimary)
                    .disabled(model.isBusy)
                    .keyboardShortcut("r", modifiers: [.command])
                } else {
                    Button("Regenerate Code") {
                        Task { await model.regeneratePairingCode() }
                    }
                    .buttonStyle(.macroid)
                    .disabled(model.isBusy || lockedOut)
                    .keyboardShortcut("r", modifiers: [.command])
                }

                Spacer()

                Button("Done") {
                    model.cancelPairing()
                    closePairingWindow()
                }
                .buttonStyle(.macroid)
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
        .macroidCard(.warning)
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
