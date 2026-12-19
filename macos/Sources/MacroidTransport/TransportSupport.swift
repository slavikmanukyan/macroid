import CryptoKit
import Foundation
import MacroidProtocol
import Security
import os

/// Injectable clock so pairing expiry and rate-limit windows are testable.
public protocol TransportClock: Sendable {
    func now() -> Date
}

public struct SystemTransportClock: TransportClock {
    public init() {}

    public func now() -> Date { Date() }
}

/// Mutable clock for unit tests. Not for production.
public final class ManualTransportClock: TransportClock, @unchecked Sendable {
    private let lock = NSLock()
    private var current: Date

    public init(_ current: Date = Date()) {
        self.current = current
    }

    public func now() -> Date {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    public func advance(by interval: TimeInterval) {
        lock.lock()
        current = current.addingTimeInterval(interval)
        lock.unlock()
    }

    public func set(_ date: Date) {
        lock.lock()
        current = date
        lock.unlock()
    }
}

enum TransportLog {
    static let logger = Logger(subsystem: "dev.macroid", category: "transport")

    static func info(_ message: String) {
        logger.info("\(message, privacy: .public)")
    }

    static func error(_ message: String) {
        logger.error("\(message, privacy: .public)")
    }
}

enum ConstantTime {
    /// Length-independent equality. Always walks the longer buffer.
    static func equals(_ lhs: String, _ rhs: String) -> Bool {
        equals(Array(lhs.utf8), Array(rhs.utf8))
    }

    static func equals(_ lhs: [UInt8], _ rhs: [UInt8]) -> Bool {
        let count = max(lhs.count, rhs.count)
        var diff = lhs.count ^ rhs.count
        for index in 0..<count {
            let left = index < lhs.count ? lhs[index] : 0
            let right = index < rhs.count ? rhs[index] : 0
            diff |= Int(left ^ right)
        }
        return diff == 0
    }
}

enum SecureRandom {
    static func bytes(_ count: Int) -> [UInt8] {
        var buffer = [UInt8](repeating: 0, count: count)
        let status = SecRandomCopyBytes(kSecRandomDefault, count, &buffer)
        precondition(status == errSecSuccess, "SecRandomCopyBytes failed")
        return buffer
    }

    /// Cryptographically random 6-digit code, leading zeros preserved.
    static func pairingCode() -> String {
        let modulus: UInt32 = 1_000_000
        let limit = UInt32.max - (UInt32.max % modulus)
        while true {
            var value: UInt32 = 0
            let status = withUnsafeMutableBytes(of: &value) { raw in
                SecRandomCopyBytes(kSecRandomDefault, raw.count, raw.baseAddress!)
            }
            precondition(status == errSecSuccess, "SecRandomCopyBytes failed")
            if value < limit {
                return String(format: "%06u", value % modulus)
            }
        }
    }

    /// High-entropy `macroid_` token (≥128 bits). Never log the return value.
    static func deviceToken() -> DeviceToken {
        let payload = base64URL(Data(bytes(32)))
        return DeviceToken(MacroidConstants.tokenPrefix + payload)
    }

    static func base64URL(_ data: Data) -> String {
        data.base64EncodedString()
            .replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_")
            .replacingOccurrences(of: "=", with: "")
    }
}

enum SourceAddress {
    /// Normalize a remote host for bind-policy checks.
    static func normalize(_ host: String) -> String {
        var value = TailscaleHost.stripBrackets(host)
        if let zone = value.firstIndex(of: "%") {
            value = String(value[..<zone])
        }
        let lowered = value.lowercased()
        if lowered.hasPrefix("::ffff:") {
            let mapped = String(lowered.dropFirst("::ffff:".count))
            if mapped.contains(".") {
                return mapped
            }
        }
        return lowered
    }

    static func isAllowed(_ host: String, allowLoopback: Bool) -> Bool {
        let normalized = normalize(host)
        if normalized == "0.0.0.0" || normalized == "::" {
            return false
        }
        return TransportBindPolicy.isAllowedBindAddress(normalized, allowLoopback: allowLoopback)
    }
}

enum PairingCodeFormat {
    static func isWellFormed(_ code: String) -> Bool {
        code.count == MacroidConstants.pairingCodeDigits && code.allSatisfy(\.isNumber)
    }
}

enum PairingRequestValidation {
    static func validate(_ request: PairingRequest) -> Bool {
        guard PairingCodeFormat.isWellFormed(request.pairingCode) else { return false }
        guard (1...64).contains(request.deviceName.count) else { return false }
        let semver = #"^[0-9]+\.[0-9]+\.[0-9]+([.-][0-9A-Za-z.]+)?$"#
        return request.appVersion.range(of: semver, options: .regularExpression) != nil
    }
}

enum TokenFormat {
    static func isWellFormed(_ raw: String) -> Bool {
        guard raw.hasPrefix(MacroidConstants.tokenPrefix) else { return false }
        guard (24...256).contains(raw.count) else { return false }
        let payload = raw.dropFirst(MacroidConstants.tokenPrefix.count)
        return payload.allSatisfy { character in
            character.isASCII && (character.isLetter || character.isNumber || character == "_" || character == "-")
        }
    }
}

enum WebSocketAccept {
    static let magic = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

    static func value(for key: String) -> String {
        let digest = Insecure.SHA1.hash(data: Data((key + magic).utf8))
        return Data(digest).base64EncodedString()
    }
}
