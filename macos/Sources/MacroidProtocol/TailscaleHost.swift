import Foundation

/// Tailscale host checks shared by discovery and transport.
public enum TailscaleHost: Sendable {
    /// Strict `100.64.0.0/10`: first octet 100, second 64–127, every octet 0–255, no leading zeros.
    public static func isCgnatIPv4(_ host: String) -> Bool {
        let parts = host.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return false }
        var octets: [Int] = []
        octets.reserveCapacity(4)
        for part in parts {
            guard let value = parseOctet(part) else { return false }
            octets.append(value)
        }
        return octets[0] == 100 && (64...127).contains(octets[1])
    }

    public static func isTailscaleIPv6ULA(_ host: String) -> Bool {
        let trimmed = stripBrackets(host).lowercased()
        return trimmed.hasPrefix("fd7a:115c:a1e0:")
    }

    public static func isMagicDNS(_ host: String) -> Bool {
        let lowered = host.lowercased()
        return lowered.hasSuffix(".ts.net") && lowered != "ts.net" && !lowered.contains(":")
    }

    public static func isTailscaleHost(_ host: String) -> Bool {
        isMagicDNS(host) || isCgnatIPv4(host) || isTailscaleIPv6ULA(host)
    }

    /// Wrap IPv6 literals that contain `:` in `[...]` when they are not already bracketed.
    public static func urlHost(_ host: String) -> String {
        if host.hasPrefix("[") && host.hasSuffix("]") {
            return host
        }
        if host.contains(":") {
            return "[\(host)]"
        }
        return host
    }

    public static func stripBrackets(_ host: String) -> String {
        if host.hasPrefix("[") && host.hasSuffix("]") && host.count >= 2 {
            return String(host.dropFirst().dropLast())
        }
        return host
    }

    private static func parseOctet(_ part: Substring) -> Int? {
        guard !part.isEmpty, part.allSatisfy(\.isNumber) else { return nil }
        if part.count > 1 && part.first == "0" { return nil }
        guard let value = Int(part), (0...255).contains(value) else { return nil }
        return value
    }
}
