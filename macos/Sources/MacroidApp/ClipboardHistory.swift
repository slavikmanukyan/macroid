import Foundation
import MacroidProtocol

/// Caps recent non-sensitive clipboard rows in memory. Nothing is written to disk.
struct ClipboardHistory: Equatable, Sendable {
    static let capacity = 20

    private(set) var entries: [ClipboardHistoryEntry] = []

    mutating func record(
        text: String,
        sha256: String,
        byteLength: Int,
        originApp: String?,
        sensitive: Bool,
        direction: ClipboardHistoryEntry.Direction,
        at date: Date = Date()
    ) {
        guard !sensitive else { return }
        guard !text.isEmpty else { return }
        if let latest = entries.first, latest.sha256 == sha256 {
            return
        }
        var entry = ClipboardHistoryEntry(
            id: UUID(),
            text: text,
            sha256: sha256,
            byteLength: byteLength,
            recordedAt: date,
            originApp: originApp,
            direction: direction
        )
        if text.hasPrefix("[image]") {
            entry.kind = .image
        }
        entries.insert(entry, at: 0)
        if entries.count > Self.capacity {
            entries.removeLast(entries.count - Self.capacity)
        }
    }

    mutating func record(
        snapshot: ClipboardSnapshot,
        originApp: String? = nil,
        sensitive: Bool = false,
        direction: ClipboardHistoryEntry.Direction,
        at date: Date = Date()
    ) {
        record(
            text: snapshot.text,
            sha256: snapshot.sha256,
            byteLength: snapshot.byteLength,
            originApp: originApp,
            sensitive: sensitive,
            direction: direction,
            at: date
        )
    }

    mutating func clear() {
        entries.removeAll()
    }
}
