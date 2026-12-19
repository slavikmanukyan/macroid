import Foundation
import MacroidProtocol
import Security

/// Pairing helpers: cryptographically random codes, protocol TTL, and `macroid://pair` URIs.
enum PairingSupport: Sendable {
    /// Protocol TTL is 300 seconds (`MacroidConstants.pairingTTLSeconds`).
    static var ttlSeconds: TimeInterval { MacroidConstants.pairingTTLSeconds }

    static func randomCode() -> String {
        // Rejection sampling keeps the 6-digit code uniform, including leading zeros.
        let limit: UInt32 = 4_294_000_000
        while true {
            var value: UInt32 = 0
            let status = withUnsafeMutableBytes(of: &value) { buffer in
                SecRandomCopyBytes(kSecRandomDefault, buffer.count, buffer.baseAddress!)
            }
            if status != errSecSuccess {
                value = UInt32.random(in: 0...UInt32.max)
            }
            if value < limit {
                return String(format: "%06u", value % 1_000_000)
            }
        }
    }

    static func isValidCode(_ code: String) -> Bool {
        code.count == MacroidConstants.pairingCodeDigits && code.allSatisfy(\.isNumber)
    }

    /// Protocol URI plus `name` so Android's `MacroidQrParser` can label the Mac.
    /// Example host: `my-mac.tailnet.ts.net`.
    static func uri(
        host: String,
        port: Int,
        code: String,
        deviceId: LowercaseUUID,
        deviceName: String
    ) -> String {
        var components = URLComponents()
        components.scheme = "macroid"
        components.host = "pair"
        components.queryItems = [
            URLQueryItem(name: "v", value: String(MacroidConstants.protocolVersion)),
            URLQueryItem(name: "host", value: host),
            URLQueryItem(name: "port", value: String(port)),
            URLQueryItem(name: "code", value: code),
            URLQueryItem(name: "deviceId", value: deviceId.description),
            URLQueryItem(name: "name", value: deviceName)
        ]
        return components.string ?? ""
    }

    /// Accept both `name` (Android) and `deviceName` (legacy Mac QR codes).
    static func deviceName(from uri: String) -> String? {
        guard let components = URLComponents(string: uri) else { return nil }
        let items = components.queryItems ?? []
        let raw = items.first(where: { $0.name == "name" })?.value
            ?? items.first(where: { $0.name == "deviceName" })?.value
        let trimmed = raw?.trimmingCharacters(in: .whitespacesAndNewlines) ?? ""
        return trimmed.isEmpty ? nil : trimmed
    }

    static func session(
        host: String,
        port: Int,
        deviceId: LowercaseUUID,
        deviceName: String,
        code: String = randomCode(),
        now: Date = Date(),
        ttl: TimeInterval = ttlSeconds
    ) -> PairingSession {
        let expiresAt = now.addingTimeInterval(ttl)
        return PairingSession(
            code: code,
            host: host,
            port: port,
            deviceId: deviceId,
            deviceName: deviceName,
            expiresAt: expiresAt,
            uri: uri(
                host: host,
                port: port,
                code: code,
                deviceId: deviceId,
                deviceName: deviceName
            )
        )
    }

    static func session(from qr: PairingQR, deviceName: String, fallbackHost: String, fallbackPort: Int) -> PairingSession {
        let host = qr.host.isEmpty ? fallbackHost : qr.host
        let port = qr.port
        let expiresAt = qr.expiresAt ?? Date().addingTimeInterval(ttlSeconds)
        return PairingSession(
            code: qr.pairingCode,
            host: host,
            port: port == 0 ? fallbackPort : port,
            deviceId: qr.deviceId,
            deviceName: deviceName,
            expiresAt: expiresAt,
            uri: uri(
                host: host,
                port: port == 0 ? fallbackPort : port,
                code: qr.pairingCode,
                deviceId: qr.deviceId,
                deviceName: deviceName
            )
        )
    }

    static func countdownLabel(remainingSeconds: Int) -> String {
        let clamped = max(0, remainingSeconds)
        let minutes = clamped / 60
        let seconds = clamped % 60
        return String(format: "%d:%02d", minutes, seconds)
    }
}
