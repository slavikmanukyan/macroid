import Foundation
import MacroidProtocol

public struct PeerEndpoint: Hashable, Sendable {
    public var host: String
    public var port: Int

    public init(host: String, port: Int = MacroidConstants.defaultPort) {
        self.host = host
        self.port = port
    }

    /// Host prepared for URL construction. IPv6 literals are bracketed.
    public var urlHost: String {
        TailscaleHost.urlHost(host)
    }

    public var httpBase: URL? {
        URL(string: "http://\(urlHost):\(port)")
    }

    public var wsURL: URL? {
        URL(string: "ws://\(urlHost):\(port)\(MacroidConstants.wsPath)")
    }

    public var wssURL: URL? {
        URL(string: "wss://\(urlHost):\(port)\(MacroidConstants.wsPath)")
    }
}

public struct DeviceToken: Hashable, Sendable, CustomStringConvertible, CustomDebugStringConvertible {
    public var raw: String

    public init(_ raw: String) {
        self.raw = raw
    }

    public var authorizationHeader: String {
        "Bearer \(raw)"
    }

    public var description: String { "DeviceToken(***)" }

    public var debugDescription: String { "DeviceToken(***)" }
}

public protocol MacroidServing: AnyObject, Sendable {
    var endpoint: PeerEndpoint { get }
    func start() async throws
    func stop() async throws
}

public protocol MacroidClient: AnyObject, Sendable {
    func connect(to endpoint: PeerEndpoint, token: DeviceToken) async throws
    func send(_ envelope: AnyEnvelope) async throws
    func disconnect() async
}

public protocol PairingService: Sendable {
    func beginPairing() async throws -> PairingQR
    func completePairing(_ request: PairingRequest) async throws -> PairingResponse
    func revoke(token: DeviceToken) async throws
    func invalidateActivePairing() async
    func pairedDevices() async -> [PairedDevice]
}

extension PairingService {
    public func invalidateActivePairing() async {}
    public func pairedDevices() async -> [PairedDevice] { [] }
}

/// Host HTTP + WebSocket server bound to the Tailscale interface.
/// Implementation belongs to the transport agent; this type is the seam.
/// Inbound envelopes MUST be dispatched through `MessageRouter`, not a
/// single process-wide callback.
public protocol TailscaleBoundServer: MacroidServing {
    /// Must be a CGNAT address (`100.64.0.0/10`), Tailscale IPv6 ULA, or loopback in development.
    var bindAddress: String { get }
    var router: MessageRouter { get }
}

public enum TransportError: Error, Equatable, Sendable {
    case notOnTailnet(String)
    case unauthorized
    case pairingCodeInvalid
    case pairingRateLimited
    case alreadyPaired
    case capabilityMismatch
    case heartbeatTimeout
    case frameTooLarge
}

public enum TransportBindPolicy: Sendable {
    /// Production bind / source check: CGNAT `100.64.0.0/10`, Tailscale IPv6 ULA, or loopback in development.
    public static func isAllowedBindAddress(_ address: String, allowLoopback: Bool) -> Bool {
        if TailscaleHost.isCgnatIPv4(address) || TailscaleHost.isTailscaleIPv6ULA(address) {
            return true
        }
        if allowLoopback && (address == "127.0.0.1" || address == "::1") {
            return true
        }
        return false
    }
}
