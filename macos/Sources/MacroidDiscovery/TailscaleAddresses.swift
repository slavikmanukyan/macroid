import Foundation
import MacroidProtocol

#if canImport(Darwin)
import Darwin
#elseif canImport(Glibc)
import Glibc
#endif

/// Tailscale address helpers used by discovery.
///
/// `MacroidProtocol.TailscaleHost` already enforces strict CGNAT and MagicDNS.
/// IPv6 ULA checks here go further than a `fd7a:115c:a1e0:` prefix: the string
/// must be a full RFC 4291 address inside `fd7a:115c:a1e0::/48`.
public enum TailscaleAddresses: Sendable {
    /// Strip whitespace and every trailing `.` from a DNS name.
    ///
    /// `tailscale status --json` returns `DNSName` as an FQDN with a trailing
    /// dot (`my-mac.tailnet.ts.net.`). MagicDNS validation requires `*.ts.net`
    /// with no trailing dot, otherwise callers fall back to CGNAT.
    public static func normalizedDNSName(_ raw: String) -> String {
        var name = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        while name.hasSuffix(".") {
            name.removeLast()
        }
        return name
    }

    public static func isMagicDNS(_ host: String) -> Bool {
        TailscaleHost.isMagicDNS(normalizedDNSName(host))
    }

    public static func isCgnatIPv4(_ host: String) -> Bool {
        TailscaleHost.isCgnatIPv4(host.trimmingCharacters(in: .whitespacesAndNewlines))
    }

    /// True when `host` is a syntactically valid IPv6 address in Tailscale's
    /// `fd7a:115c:a1e0::/48` ULA range. Malformed strings that merely start
    /// with the prefix are rejected.
    public static func isTailscaleIPv6ULA(_ host: String) -> Bool {
        let trimmed = TailscaleHost.stripBrackets(
            host.trimmingCharacters(in: .whitespacesAndNewlines)
        )
        guard let bytes = ipv6Bytes(trimmed) else { return false }
        return bytes[0] == 0xfd
            && bytes[1] == 0x7a
            && bytes[2] == 0x11
            && bytes[3] == 0x5c
            && bytes[4] == 0xa1
            && bytes[5] == 0xe0
    }

    /// MagicDNS (`*.ts.net`), strict CGNAT IPv4, or strict Tailscale IPv6 ULA.
    public static func isTailscaleHost(_ host: String) -> Bool {
        let trimmed = host.trimmingCharacters(in: .whitespacesAndNewlines)
        if isMagicDNS(trimmed) { return true }
        if isCgnatIPv4(trimmed) { return true }
        if isTailscaleIPv6ULA(trimmed) { return true }
        return false
    }

    /// Keep only CGNAT IPv4 and valid Tailscale IPv6 ULA literals, preserving order.
    public static func sanitizedTailscaleIPs(_ ips: [String]) -> [String] {
        ips.compactMap { raw in
            let ip = TailscaleHost.stripBrackets(raw.trimmingCharacters(in: .whitespacesAndNewlines))
            if isCgnatIPv4(ip) { return ip }
            if isTailscaleIPv6ULA(ip) { return ip.lowercased() }
            return nil
        }
    }

    /// Parse `host` as RFC 4291 IPv6. Returns 16 network-order bytes, or `nil`.
    static func ipv6Bytes(_ host: String) -> [UInt8]? {
        guard !host.isEmpty, !host.contains("%"), !host.contains("/") else { return nil }
        guard let parsed = parseRFC4291IPv6(host) else { return nil }
        #if canImport(Darwin) || canImport(Glibc)
        guard inetPtonIPv6(host) != nil else { return nil }
        #endif
        return parsed
    }

    #if canImport(Darwin) || canImport(Glibc)
    private static func inetPtonIPv6(_ host: String) -> [UInt8]? {
        var addr = in6_addr()
        let result = host.withCString { pointer in
            inet_pton(AF_INET6, pointer, &addr)
        }
        guard result == 1 else { return nil }
        return withUnsafeBytes(of: &addr) { Array($0) }
    }
    #endif

    /// Pure-Swift RFC 4291 parser (also used as a cross-check against `inet_pton`).
    static func parseRFC4291IPv6(_ host: String) -> [UInt8]? {
        let lowered = host.lowercased()
        guard !lowered.isEmpty else { return nil }

        let halves = lowered.split(separator: "::", omittingEmptySubsequences: false)
        guard halves.count <= 2 else { return nil }

        let hasCompression = halves.count == 2
        let left = halves[0]
        let right = hasCompression ? halves[1] : Substring("")

        guard let leftGroups = parseHextetList(left, allowIPv4Tail: !hasCompression || right.isEmpty) else {
            return nil
        }
        guard let rightGroups = parseHextetList(right, allowIPv4Tail: true) else {
            return nil
        }

        // An IPv4 tail is only legal at the end of the address.
        if leftGroups.usedIPv4 && (hasCompression && !right.isEmpty) {
            return nil
        }

        let leftCount = leftGroups.hextets.count
        let rightCount = rightGroups.hextets.count

        let hextets: [UInt16]
        if hasCompression {
            let missing = 8 - leftCount - rightCount
            guard missing >= 1 else { return nil }
            hextets = leftGroups.hextets + Array(repeating: 0, count: missing) + rightGroups.hextets
        } else {
            guard leftCount == 8, rightCount == 0 else { return nil }
            hextets = leftGroups.hextets
        }

        guard hextets.count == 8 else { return nil }
        var bytes: [UInt8] = []
        bytes.reserveCapacity(16)
        for group in hextets {
            bytes.append(UInt8(group >> 8))
            bytes.append(UInt8(group & 0xff))
        }
        return bytes
    }

    private struct ParsedHextets {
        var hextets: [UInt16]
        var usedIPv4: Bool
    }

    private static func parseHextetList(_ part: Substring, allowIPv4Tail: Bool) -> ParsedHextets? {
        if part.isEmpty {
            return ParsedHextets(hextets: [], usedIPv4: false)
        }
        // A leading or trailing single colon is illegal (`:1::` is represented via `::` split).
        if part.hasPrefix(":") || part.hasSuffix(":") {
            return nil
        }

        let tokens = part.split(separator: ":", omittingEmptySubsequences: false)
        var hextets: [UInt16] = []
        hextets.reserveCapacity(tokens.count)

        for (index, token) in tokens.enumerated() {
            if token.isEmpty { return nil }
            if token.contains(".") {
                guard allowIPv4Tail, index == tokens.count - 1 else { return nil }
                guard let ipv4 = parseEmbeddedIPv4(token) else { return nil }
                hextets.append(contentsOf: ipv4)
                return ParsedHextets(hextets: hextets, usedIPv4: true)
            }
            guard let value = parseHextet(token) else { return nil }
            hextets.append(value)
        }
        return ParsedHextets(hextets: hextets, usedIPv4: false)
    }

    private static func parseHextet(_ token: Substring) -> UInt16? {
        guard (1...4).contains(token.count) else { return nil }
        var value: UInt16 = 0
        for scalar in token.unicodeScalars {
            let digit: UInt16
            switch scalar.value {
            case 0x30...0x39: digit = UInt16(scalar.value - 0x30)
            case 0x61...0x66: digit = UInt16(scalar.value - 0x61 + 10)
            default: return nil
            }
            value = (value << 4) | digit
        }
        return value
    }

    private static func parseEmbeddedIPv4(_ token: Substring) -> [UInt16]? {
        let parts = token.split(separator: ".", omittingEmptySubsequences: false)
        guard parts.count == 4 else { return nil }
        var octets: [UInt16] = []
        octets.reserveCapacity(4)
        for part in parts {
            guard !part.isEmpty, part.allSatisfy(\.isNumber) else { return nil }
            if part.count > 1 && part.first == "0" { return nil }
            guard let value = UInt16(part), value <= 255 else { return nil }
            octets.append(value)
        }
        return [
            (octets[0] << 8) | octets[1],
            (octets[2] << 8) | octets[3]
        ]
    }
}
