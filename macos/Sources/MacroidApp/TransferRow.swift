import AppKit
import MacroidProtocol
import SwiftUI

/// Shared incoming-offer, active-transfer, and completion UI for the menu bar popover.
struct TransferSection: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if hasVisibleTransfer {
            transferStack
        }
    }

    private var hasVisibleTransfer: Bool {
        model.pendingFileDrop != nil
            || model.fileDropProgress != nil
            || model.mediaProgress != nil
            || model.lastReceivedFileName != nil
    }

    private var transferStack: some View {
        VStack(alignment: .leading, spacing: 8) {
            if let pending = model.pendingFileDrop {
                IncomingFileDropCard(
                    pending: pending,
                    onAccept: { Task { await model.acceptIncomingFileDrop() } },
                    onDecline: { Task { await model.declineIncomingFileDrop() } }
                )
            }

            if let progress = model.fileDropProgress {
                TransferRow(
                    inbound: progress.direction == .inbound,
                    title: progress.direction == .inbound
                        ? "Receiving \(progress.filename)"
                        : "Sending \(progress.filename)",
                    fraction: progress.fraction,
                    bytesTransferred: progress.bytesTransferred,
                    byteLength: progress.byteLength,
                    onCancel: { Task { await model.cancelFileDrop() } }
                )
            } else if let progress = model.mediaProgress {
                TransferRow(
                    inbound: model.mediaTransferInbound,
                    title: model.mediaTransferLabel ?? "Transferring media",
                    fraction: progress,
                    bytesTransferred: model.mediaBytesTransferred,
                    byteLength: model.mediaByteLength,
                    onCancel: { model.cancelMediaTransfer() }
                )
            }

            if let name = model.lastReceivedFileName {
                TransferCompletionChip(
                    filename: name,
                    onShowInFinder: { model.revealLastReceivedFile() }
                )
            }
        }
    }
}

struct IncomingFileDropCard: View {
    let pending: PendingFileDrop
    let onAccept: () -> Void
    let onDecline: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("Incoming file")
                .font(.caption)
                .foregroundStyle(.secondary)
            HStack(alignment: .top, spacing: 8) {
                Image(systemName: TransferFormatting.symbolName(forFilename: pending.sanitizedFilename))
                    .font(.title3)
                    .foregroundStyle(.secondary)
                    .frame(width: 22)
                VStack(alignment: .leading, spacing: 2) {
                    Text(pending.sanitizedFilename)
                        .font(.body.weight(.medium))
                        .lineLimit(2)
                    Text(TransferFormatting.incomingOfferCaption(
                        byteLength: pending.offer.byteLength,
                        senderName: pending.senderName
                    ))
                    .font(.caption)
                    .foregroundStyle(.secondary)
                }
                Spacer(minLength: 0)
            }
            HStack {
                Spacer()
                Button("Decline", action: onDecline)
                    .buttonStyle(.bordered)
                Button("Accept", action: onAccept)
                    .buttonStyle(.borderedProminent)
                    .keyboardShortcut(.defaultAction)
            }
        }
        .padding(8)
        .background(Color.accentColor.opacity(0.08), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Incoming file \(pending.sanitizedFilename) from \(pending.senderName)")
    }
}

struct TransferRow: View {
    let inbound: Bool
    let title: String
    let fraction: Double
    let bytesTransferred: Int?
    let byteLength: Int?
    let onCancel: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack(spacing: 8) {
                Image(systemName: inbound ? "arrow.down.circle" : "arrow.up.circle")
                    .foregroundStyle(.secondary)
                Text(title)
                    .font(.caption)
                    .lineLimit(1)
                Spacer(minLength: 0)
                Button(action: onCancel) {
                    Image(systemName: "xmark.circle.fill")
                        .foregroundStyle(.secondary)
                }
                .buttonStyle(.borderless)
                .help("Cancel transfer")
                .accessibilityLabel("Cancel transfer")
            }
            ProgressView(value: fraction)
            Text(caption)
                .font(.caption2)
                .foregroundStyle(.secondary)
        }
        .accessibilityElement(children: .contain)
    }

    private var caption: String {
        if let bytesTransferred, let byteLength {
            return TransferFormatting.progressCaption(
                transferred: bytesTransferred,
                total: byteLength,
                fraction: fraction
            )
        }
        return TransferFormatting.percent(fraction)
    }
}

struct TransferCompletionChip: View {
    let filename: String
    let onShowInFinder: () -> Void

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "checkmark.circle.fill")
                .foregroundStyle(.green)
            Text("Saved \(filename) to Downloads")
                .font(.caption)
                .lineLimit(2)
            Spacer(minLength: 0)
            Button("Show in Finder", action: onShowInFinder)
                .buttonStyle(.borderless)
                .font(.caption)
        }
        .padding(8)
        .background(Color.green.opacity(0.10), in: RoundedRectangle(cornerRadius: 8, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityLabel("Saved \(filename) to Downloads")
    }
}
