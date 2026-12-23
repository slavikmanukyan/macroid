import Foundation

/// Relative browse path: empty string is the phone root. No `..`, no absolute paths.
public enum FileBrowsePath: Sendable {
    public static let maxBytes = 512
    public static let roots = ["Downloads", "Documents", "Pictures", "Movies"]

    public static func sanitize(_ raw: String) -> String? {
        if raw.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) || $0.value == 0x7F }) {
            return nil
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.isEmpty { return "" }
        if trimmed.hasPrefix("/") || trimmed.hasPrefix("\\") { return nil }
        if trimmed.contains("\\") { return nil }
        let parts = trimmed.split(separator: "/", omittingEmptySubsequences: false).map(String.init)
        if parts.contains(where: { $0.isEmpty || $0 == "." || $0 == ".." }) { return nil }
        let joined = parts.joined(separator: "/")
        if joined.utf8.count > maxBytes { return nil }
        return joined
    }

    public static func parent(of path: String) -> String {
        guard let sanitized = sanitize(path), !sanitized.isEmpty else { return "" }
        if let slash = sanitized.lastIndex(of: "/") {
            return String(sanitized[..<slash])
        }
        return ""
    }

    public static func joining(_ path: String, _ name: String) -> String? {
        guard let base = sanitize(path), let leaf = FileNameSanitizer.sanitize(name) else { return nil }
        return sanitize(base.isEmpty ? leaf : "\(base)/\(leaf)")
    }
}

public struct FileListRequest: Codable, Sendable, Equatable {
    public var path: String

    public init(path: String = "") {
        self.path = path
    }
}

public struct FileListEntry: Codable, Sendable, Equatable, Identifiable {
    public var name: String
    public var directory: Bool
    public var byteLength: Int?
    public var modifiedAt: String?

    public var id: String { name }

    public init(name: String, directory: Bool, byteLength: Int? = nil, modifiedAt: String? = nil) {
        self.name = name
        self.directory = directory
        self.byteLength = byteLength
        self.modifiedAt = modifiedAt
    }
}

public struct FileListResult: Codable, Sendable, Equatable {
    public var path: String
    public var entries: [FileListEntry]
    public var error: String?

    public init(path: String, entries: [FileListEntry], error: String? = nil) {
        self.path = path
        self.entries = entries
        self.error = error
    }
}

public struct FilePullRequest: Codable, Sendable, Equatable {
    public var path: String

    public init(path: String) {
        self.path = path
    }
}

public struct FileRenameRequest: Codable, Sendable, Equatable {
    public var path: String
    public var newName: String

    public init(path: String, newName: String) {
        self.path = path
        self.newName = newName
    }
}

public struct FileDeleteRequest: Codable, Sendable, Equatable {
    public var path: String

    public init(path: String) {
        self.path = path
    }
}

public struct FileMutateResult: Codable, Sendable, Equatable {
    public var path: String
    public var ok: Bool
    public var error: String?
    public var newPath: String?

    public init(path: String, ok: Bool, error: String? = nil, newPath: String? = nil) {
        self.path = path
        self.ok = ok
        self.error = error
        self.newPath = newPath
    }
}
