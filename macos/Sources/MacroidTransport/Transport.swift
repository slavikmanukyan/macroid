import Foundation
import MacroidProtocol

public struct PeerEndpoint: Hashable, Sendable {
    public var host: String
    public var port: Int

    public init(host: String, port: Int = MacroidConstants.defaultPort) {
        self.host = host
        self.port = port
    }

    public var httpBase: URL? {
        URL(string: "http://\(host):\(port)")
    }

    public var wsURL: URL? {
        URL(string: "ws://\(host):\(port)\(MacroidConstants.wsPath)")
    }
}

public struct DeviceToken: Hashable, Sendable {
    public var raw: String

    public init(_ raw: String) {
        self.raw = raw
    }

    public var authorizationHeader: String {
        "Bearer \(raw)"
    }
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
