import CryptoKit
import Foundation

public struct FileDropOffer: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var filename: String
    public var byteLength: Int
    public var sha256: String
    public var mimeType: String?
    public var chunkSize: Int

    public init(
        transferId: LowercaseUUID = LowercaseUUID(),
        filename: String,
        byteLength: Int,
        sha256: String,
        mimeType: String? = nil,
        chunkSize: Int = MacroidConstants.fileDropChunkBytes
    ) {
        self.transferId = transferId
        self.filename = filename
        self.byteLength = byteLength
        self.sha256 = sha256
        self.mimeType = mimeType
        self.chunkSize = chunkSize
    }
}

public struct FileDropAccept: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var accepted: Bool
    public var resumeOffset: Int
    public var reason: String?

    public init(
        transferId: LowercaseUUID,
        accepted: Bool,
        resumeOffset: Int = 0,
        reason: String? = nil
    ) {
        self.transferId = transferId
        self.accepted = accepted
        self.resumeOffset = resumeOffset
        self.reason = reason
    }
}

public struct FileDropChunk: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var index: Int
    public var offset: Int
    public var byteLength: Int
    public var sha256: String
    public var data: String

    public init(
        transferId: LowercaseUUID,
        index: Int,
        offset: Int,
        byteLength: Int,
        sha256: String,
        data: String
    ) {
        self.transferId = transferId
        self.index = index
        self.offset = offset
        self.byteLength = byteLength
        self.sha256 = sha256
        self.data = data
    }

    public static func make(
        transferId: LowercaseUUID,
        index: Int,
        offset: Int,
        bytes: Data
    ) -> FileDropChunk {
        FileDropChunk(
            transferId: transferId,
            index: index,
            offset: offset,
            byteLength: bytes.count,
            sha256: FileDropDigest.sha256(of: bytes),
            data: bytes.base64EncodedString()
        )
    }

    public func decodedBytes() throws -> Data {
        guard let bytes = Data(base64Encoded: data) else {
            throw FileDropError.invalidChunk
        }
        guard bytes.count == byteLength else {
            throw FileDropError.byteLengthMismatch
        }
        guard FileDropDigest.sha256(of: bytes) == sha256 else {
            throw FileDropError.hashMismatch
        }
        return bytes
    }
}

public struct FileDropComplete: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var sha256: String
    public var byteLength: Int

    public init(transferId: LowercaseUUID, sha256: String, byteLength: Int) {
        self.transferId = transferId
        self.sha256 = sha256
        self.byteLength = byteLength
    }
}

public struct FileDropCancel: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var reason: String?

    public init(transferId: LowercaseUUID, reason: String? = nil) {
        self.transferId = transferId
        self.reason = reason
    }
}

/// Receiver confirmation that a completed drop was verified and saved.
public struct FileDropAck: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var filename: String

    public init(transferId: LowercaseUUID, filename: String) {
        self.transferId = transferId
        self.filename = filename
    }
}

public enum FileDropDigest: Sendable {
    public static func sha256(of data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    public static func sha256(ofFile url: URL) throws -> (hash: String, byteLength: Int) {
        let handle = try FileHandle(forReadingFrom: url)
        defer { try? handle.close() }
        var hasher = SHA256()
        var total = 0
        while true {
            let chunk = try handle.read(upToCount: MacroidConstants.fileDropChunkBytes) ?? Data()
            if chunk.isEmpty { break }
            hasher.update(data: chunk)
            total += chunk.count
        }
        let digest = hasher.finalize().map { String(format: "%02x", $0) }.joined()
        return (digest, total)
    }
}

/// Strict drop-filename sanitizer. Strips path components and rejects traversal.
public enum FileNameSanitizer: Sendable {
    public static let nameMaxBytes = 255

    public static func sanitize(_ raw: String) -> String? {
        if raw.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) || $0.value == 0x7F }) {
            return nil
        }
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }

        let separators = CharacterSet(charactersIn: "/\\")
        let parts = trimmed.components(separatedBy: separators).filter { !$0.isEmpty }
        if parts.contains(where: { $0 == ".." || $0 == "." }) {
            return nil
        }
        guard var base = parts.last else { return nil }
        if base == "." || base == ".." { return nil }
        if base.unicodeScalars.contains(where: { CharacterSet.controlCharacters.contains($0) }) {
            return nil
        }
        if base.contains("/") || base.contains("\\") { return nil }
        while base.hasPrefix(".") {
            base.removeFirst()
        }
        if base.isEmpty || base == "." || base == ".." { return nil }
        if utf8ByteCount(base) > nameMaxBytes { return nil }
        if isReservedName(base) { return nil }
        return base
    }

    /// Windows reserved device names are rejected even on POSIX hosts so a
    /// drop cannot create `CON` / `NUL` / `COM1` on a later hop.
    public static func isReservedName(_ filename: String) -> Bool {
        let stem = filename.split(separator: ".", maxSplits: 1, omittingEmptySubsequences: false)
            .first
            .map(String.init)?
            .uppercased() ?? filename.uppercased()
        let reserved: Set<String> = [
            "CON", "PRN", "AUX", "NUL",
            "COM1", "COM2", "COM3", "COM4", "COM5", "COM6", "COM7", "COM8", "COM9",
            "LPT1", "LPT2", "LPT3", "LPT4", "LPT5", "LPT6", "LPT7", "LPT8", "LPT9"
        ]
        return reserved.contains(stem)
    }

    public static func collisionSafeName(_ filename: String, existing: Set<String>) -> String {
        let fitted = fitToNameMax(filename)
        if !existing.contains(fitted) {
            return fitted
        }
        let ns = fitted as NSString
        let ext = ns.pathExtension
        let stem = ext.isEmpty ? fitted : ns.deletingPathExtension
        var index = 1
        while true {
            let suffix = ext.isEmpty ? " (\(index))" : " (\(index)).\(ext)"
            let candidate = fitStem(stem, suffix: suffix)
            if !existing.contains(candidate) {
                return candidate
            }
            index += 1
        }
    }

    public static func utf8ByteCount(_ value: String) -> Int {
        value.utf8.count
    }

    private static func fitToNameMax(_ filename: String) -> String {
        if utf8ByteCount(filename) <= nameMaxBytes { return filename }
        return truncateUTF8(filename, maxBytes: nameMaxBytes)
    }

    private static func fitStem(_ stem: String, suffix: String) -> String {
        let budget = max(1, nameMaxBytes - utf8ByteCount(suffix))
        let fittedStem = utf8ByteCount(stem) <= budget ? stem : truncateUTF8(stem, maxBytes: budget)
        return fittedStem + suffix
    }

    private static func truncateUTF8(_ value: String, maxBytes: Int) -> String {
        guard maxBytes > 0 else { return "" }
        var end = value.endIndex
        while end > value.startIndex && utf8ByteCount(String(value[..<end])) > maxBytes {
            end = value.index(before: end)
        }
        return String(value[..<end])
    }
}

public enum FileDropError: Error, Equatable, Sendable {
    case invalidFilename
    case tooLarge
    case hashMismatch
    case byteLengthMismatch
    case invalidChunk
    case unexpectedOffset
    case unknownTransfer
    case notAccepted
    case busy
    case cancelled
    case ioFailure
}

public struct FileDropProgress: Equatable, Sendable {
    public var transferId: String
    public var filename: String
    public var bytesTransferred: Int
    public var byteLength: Int
    public var direction: Direction

    public enum Direction: String, Sendable {
        case inbound
        case outbound
    }

    public var fraction: Double {
        guard byteLength > 0 else { return 1 }
        return min(1, Double(bytesTransferred) / Double(byteLength))
    }
}

public struct PendingFileDrop: Equatable, Sendable {
    public var offer: FileDropOffer
    public var senderName: String
    public var sanitizedFilename: String
}
