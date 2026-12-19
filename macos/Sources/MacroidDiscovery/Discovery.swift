import Foundation
import MacroidProtocol

public struct TailscalePeer: Hashable, Sendable, Codable {
    public var id: String
    public var hostname: String
    public var dnsName: String
    public var tailscaleIPs: [String]
    public var online: Bool
    public var os: String?

    public init(
        id: String,
        hostname: String,
        dnsName: String,
        tailscaleIPs: [String],
        online: Bool,
        os: String? = nil
    ) {
        self.id = id
        self.hostname = hostname
        self.dnsName = dnsName
        self.tailscaleIPs = tailscaleIPs
        self.online = online
        self.os = os
    }

    /// Prefer MagicDNS, then the first CGNAT IPv4.
    public var preferredHost: String {
        if TailscaleHost.isMagicDNS(dnsName) { return dnsName }
        if let ip = tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) }) { return ip }
        return hostname
    }
}

public struct TailscaleSelf: Hashable, Sendable, Codable {
    public var hostname: String
    public var dnsName: String
    public var tailscaleIPs: [String]
    public var online: Bool

    public init(hostname: String, dnsName: String, tailscaleIPs: [String], online: Bool) {
        self.hostname = hostname
        self.dnsName = dnsName
        self.tailscaleIPs = tailscaleIPs
        self.online = online
    }
}

/// Discovers peers on the local tailnet via `tailscale status --json` or LocalAPI.
public protocol TailscaleDiscovering: Sendable {
    func selfStatus() async throws -> TailscaleSelf
    func peers() async throws -> [TailscalePeer]
}

public enum DiscoveryError: Error, Equatable, Sendable {
    case tailscaleNotInstalled
    case tailscaleNotRunning
    case jsonDecodeFailed
    case notOnTailnet
}

/// Placeholder that shells out to `tailscale status --json`. The discovery agent
/// should add LocalAPI (`http://100.100.100.100/localapi/v0/status`) as a
/// fallback and filter to Android peers.
public struct TailscaleCLIDiscovery: TailscaleDiscovering {
    public var executableURL: URL

    public init(executableURL: URL = URL(fileURLWithPath: "/usr/local/bin/tailscale")) {
        self.executableURL = executableURL
    }

    public func selfStatus() async throws -> TailscaleSelf {
        throw DiscoveryError.tailscaleNotRunning
    }

    public func peers() async throws -> [TailscalePeer] {
        throw DiscoveryError.tailscaleNotRunning
    }
}
