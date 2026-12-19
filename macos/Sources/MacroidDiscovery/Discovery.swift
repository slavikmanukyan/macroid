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
        self.dnsName = TailscaleAddresses.normalizedDNSName(dnsName)
        self.tailscaleIPs = tailscaleIPs
        self.online = online
        self.os = os
    }

    /// Prefer MagicDNS, then CGNAT IPv4, then Tailscale IPv6 ULA.
    public var preferredHost: String {
        let dns = TailscaleAddresses.normalizedDNSName(dnsName)
        if TailscaleHost.isMagicDNS(dns) { return dns }
        if let ip = tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) }) { return ip }
        if let ula = ipv6ULA { return ula }
        return hostname
    }

    public var cgnatIPv4: String? {
        tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) })
    }

    public var ipv6ULA: String? {
        tailscaleIPs.first(where: { TailscaleAddresses.isTailscaleIPv6ULA($0) })
    }

    public var magicDNSName: String? {
        let dns = TailscaleAddresses.normalizedDNSName(dnsName)
        return TailscaleHost.isMagicDNS(dns) ? dns : nil
    }

    public var isAndroid: Bool {
        os?.trimmingCharacters(in: .whitespacesAndNewlines).lowercased() == "android"
    }
}

public struct TailscaleSelf: Hashable, Sendable, Codable {
    public var hostname: String
    public var dnsName: String
    public var tailscaleIPs: [String]
    public var online: Bool

    public init(hostname: String, dnsName: String, tailscaleIPs: [String], online: Bool) {
        self.hostname = hostname
        self.dnsName = TailscaleAddresses.normalizedDNSName(dnsName)
        self.tailscaleIPs = tailscaleIPs
        self.online = online
    }

    public var magicDNSName: String? {
        let dns = TailscaleAddresses.normalizedDNSName(dnsName)
        return TailscaleHost.isMagicDNS(dns) ? dns : nil
    }

    /// Local Tailscale CGNAT IPv4 (`100.64.0.0/10`) for server binding.
    public var cgnatIPv4: String? {
        tailscaleIPs.first(where: { TailscaleHost.isCgnatIPv4($0) })
    }

    /// Local Tailscale IPv6 ULA (`fd7a:115c:a1e0::/48`).
    public var ipv6ULA: String? {
        tailscaleIPs.first(where: { TailscaleAddresses.isTailscaleIPv6ULA($0) })
    }

    /// Host advertised in pairing QR codes: MagicDNS when available, else CGNAT, else ULA.
    public var preferredPairingHost: String? {
        if let magic = magicDNSName { return magic }
        if let ip = cgnatIPv4 { return ip }
        return ipv6ULA
    }

    /// Address the host should bind: CGNAT IPv4 first, then Tailscale IPv6 ULA.
    public var bindAddress: String? {
        cgnatIPv4 ?? ipv6ULA
    }
}

public struct TailscaleStatusSnapshot: Hashable, Sendable {
    public var backendState: String?
    public var selfNode: TailscaleSelf
    public var peers: [TailscalePeer]

    public init(backendState: String?, selfNode: TailscaleSelf, peers: [TailscalePeer]) {
        self.backendState = backendState
        self.selfNode = selfNode
        self.peers = peers
    }

    public var onlinePeers: [TailscalePeer] {
        peers.filter(\.online)
    }

    public var androidPeers: [TailscalePeer] {
        peers.filter { $0.online && $0.isAndroid }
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

/// Loads `tailscale status --json` bytes from the CLI, LocalAPI, or a test double.
public protocol TailscaleStatusJSONProviding: Sendable {
    func statusJSON() async throws -> Data
}

/// In-memory JSON provider for deterministic tests.
public struct StaticTailscaleStatusJSONProvider: TailscaleStatusJSONProviding {
    public var data: Data

    public init(data: Data) {
        self.data = data
    }

    public init(utf8 json: String) {
        self.data = Data(json.utf8)
    }

    public func statusJSON() async throws -> Data {
        data
    }
}

/// Parses injected `tailscale status --json` and implements `TailscaleDiscovering`.
public struct TailscaleStatusDiscovery: TailscaleDiscovering {
    public var jsonProvider: any TailscaleStatusJSONProviding
    public var includeOfflinePeers: Bool

    public init(
        jsonProvider: any TailscaleStatusJSONProviding,
        includeOfflinePeers: Bool = false
    ) {
        self.jsonProvider = jsonProvider
        self.includeOfflinePeers = includeOfflinePeers
    }

    public func snapshot() async throws -> TailscaleStatusSnapshot {
        let data = try await jsonProvider.statusJSON()
        return try TailscaleStatusParser.parse(data)
    }

    public func selfStatus() async throws -> TailscaleSelf {
        try await snapshot().selfNode
    }

    public func peers() async throws -> [TailscalePeer] {
        let snapshot = try await snapshot()
        if includeOfflinePeers {
            return snapshot.peers
        }
        return snapshot.onlinePeers
    }

    public func androidPeers() async throws -> [TailscalePeer] {
        try await snapshot().androidPeers
    }
}

/// Shells out to `tailscale status --json`, searching common macOS CLI locations.
public struct TailscaleCLIDiscovery: TailscaleDiscovering {
    public var executableURL: URL?
    public var commandRunner: any TailscaleCommandRunning
    public var cliLocator: any TailscaleCLILocating
    public var includeOfflinePeers: Bool

    public init(
        executableURL: URL? = nil,
        commandRunner: any TailscaleCommandRunning = ProcessTailscaleCommandRunner(),
        cliLocator: any TailscaleCLILocating = FileSystemTailscaleCLILocator(),
        includeOfflinePeers: Bool = false
    ) {
        self.executableURL = executableURL
        self.commandRunner = commandRunner
        self.cliLocator = cliLocator
        self.includeOfflinePeers = includeOfflinePeers
    }

    /// Compatibility initializer matching the original skeleton default path.
    public init(executableURL: URL) {
        self.init(executableURL: Optional(executableURL))
    }

    public func selfStatus() async throws -> TailscaleSelf {
        try await statusDiscovery().selfStatus()
    }

    public func peers() async throws -> [TailscalePeer] {
        try await statusDiscovery().peers()
    }

    public func snapshot() async throws -> TailscaleStatusSnapshot {
        try await statusDiscovery().snapshot()
    }

    public func androidPeers() async throws -> [TailscalePeer] {
        try await statusDiscovery().androidPeers()
    }

    private func statusDiscovery() -> TailscaleStatusDiscovery {
        TailscaleStatusDiscovery(
            jsonProvider: TailscaleCLIStatusJSONProvider(
                executableURL: executableURL,
                commandRunner: commandRunner,
                cliLocator: cliLocator
            ),
            includeOfflinePeers: includeOfflinePeers
        )
    }
}
