import Foundation

struct FileTransferHistoryEntry: Identifiable, Equatable, Codable, Sendable {
    enum Kind: String, Codable, Sendable {
        case received
        case sent
        case delivered
        case declined
        case cancelled
        case failed
    }

    var id: UUID
    var filename: String
    var kind: Kind
    var recordedAt: Date

    var summary: String {
        switch kind {
        case .received: return "Received \(filename)"
        case .sent: return "Sent \(filename)"
        case .delivered: return "\(filename) received by the phone"
        case .declined: return "Declined \(filename)"
        case .cancelled: return "Cancelled \(filename)"
        case .failed: return "Failed \(filename)"
        }
    }
}

struct FileTransferHistory: Equatable, Sendable {
    static let capacity = 30
    static let defaultsKey = "dev.macroid.fileHistory"

    private(set) var entries: [FileTransferHistoryEntry] = []

    mutating func record(filename: String, kind: FileTransferHistoryEntry.Kind, at date: Date = Date()) {
        let trimmed = filename.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return }
        entries.insert(
            FileTransferHistoryEntry(id: UUID(), filename: trimmed, kind: kind, recordedAt: date),
            at: 0
        )
        if entries.count > Self.capacity {
            entries.removeLast(entries.count - Self.capacity)
        }
    }

    mutating func clear() {
        entries.removeAll()
    }

    static func load(from defaults: UserDefaults = .standard) -> FileTransferHistory {
        var history = FileTransferHistory()
        guard let data = defaults.data(forKey: defaultsKey),
              let decoded = try? JSONDecoder().decode([FileTransferHistoryEntry].self, from: data) else {
            return history
        }
        history.entries = Array(decoded.prefix(capacity))
        return history
    }

    func save(to defaults: UserDefaults = .standard) {
        if let data = try? JSONEncoder().encode(entries) {
            defaults.set(data, forKey: Self.defaultsKey)
        }
    }
}
