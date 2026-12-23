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
            || model.lastDeliveredFileName != nil
    }

    private var transferStack: some View {
        MacroidCard(emphasis: model.pendingFileDrop != nil ? .accent : .standard) {
            VStack(alignment: .leading, spacing: 12) {
                MacroidSectionHeader("File activity")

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
                        message: "Received \(name) and saved it to Downloads",
                        onShowInFinder: { model.revealLastReceivedFile() }
                    )
                }
            }
            if let name = model.lastDeliveredFileName {
                TransferCompletionChip(
                    filename: name,
                    message: "The phone received \(name)",
                    onShowInFinder: nil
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
        VStack(alignment: .leading, spacing: 10) {
            Text("Incoming file")
                .font(.caption.weight(.semibold))
                .foregroundStyle(.secondary)
            HStack(alignment: .top, spacing: 10) {
                Image(systemName: TransferFormatting.symbolName(forFilename: pending.sanitizedFilename))
                    .font(.title2)
                    .foregroundStyle(.tint)
                    .symbolRenderingMode(.hierarchical)
                    .frame(width: 28, height: 28)
                    .background(Color.accentColor.opacity(0.12), in: RoundedRectangle(cornerRadius: 7, style: .continuous))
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
        VStack(alignment: .leading, spacing: 8) {
            HStack(spacing: 8) {
                Image(systemName: inbound ? "arrow.down.circle.fill" : "arrow.up.circle.fill")
                    .foregroundStyle(.tint)
                    .symbolRenderingMode(.hierarchical)
                Text(title)
                    .font(.subheadline.weight(.medium))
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
                .progressViewStyle(.linear)
            Text(caption)
                .font(.caption)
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
    var message: String? = nil
    var onShowInFinder: (() -> Void)? = nil

    var body: some View {
        HStack(spacing: 8) {
            Image(systemName: "checkmark.circle.fill")
                .foregroundStyle(.green)
            Text(message ?? "Saved \(filename) to Downloads")
                .font(.caption)
                .lineLimit(2)
            Spacer(minLength: 0)
            if let onShowInFinder {
                Button("Show in Finder", action: onShowInFinder)
                    .buttonStyle(.borderless)
                    .font(.caption)
            }
        }
        .padding(10)
        .background(MacroidTheme.successFill, in: RoundedRectangle(cornerRadius: MacroidTheme.controlRadius, style: .continuous))
        .accessibilityElement(children: .contain)
        .accessibilityLabel(message ?? "Saved \(filename) to Downloads")
    }
}
