import CryptoKit
import Foundation

public struct ClipboardSnapshot: Equatable, Sendable {
    public let text: String
    public let sha256: String
    public let byteLength: Int

    public init(text: String, sha256: String, byteLength: Int) {
        self.text = text
        self.sha256 = sha256
        self.byteLength = byteLength
    }
}

/// SHA-256 over UTF-8 bytes — the v1 identity of a clipboard snapshot.
public enum ClipboardDigest: Sendable {
    public static func sha256(of data: Data) -> String {
        SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
    }

    public static func sha256(of text: String) -> String {
        sha256(of: Data(text.utf8))
    }

    public static func snapshot(of text: String) -> ClipboardSnapshot {
        let data = Data(text.utf8)
        return ClipboardSnapshot(text: text, sha256: sha256(of: data), byteLength: data.count)
    }
}
