import Foundation
import MacroidProtocol

/// Bearer + optional HMAC helpers. HMAC is optional in v1 (see PROTOCOL.md §7.5).
public enum MacroidAuth: Sendable {
    public static func bearerHeader(token: DeviceToken) -> String {
        token.authorizationHeader
    }

    public static func canonicalString(
        timestamp: String,
        method: String,
        path: String,
        body: Data
    ) -> String {
        "v1.\(timestamp).\(method).\(path).\(sha256Hex(body))"
    }

    public static func sha256Hex(_ data: Data) -> String {
        ClipboardDigest.sha256(of: data)
    }
}
