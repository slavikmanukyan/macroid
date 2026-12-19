import Foundation
import MacroidProtocol

/// Host identity advertised on `/v1/health`, `/v1/capabilities`, and pairing.
public struct HostIdentity: Sendable, Equatable {
    public var deviceId: LowercaseUUID
    public var deviceName: String
    public var appVersion: String
    public var capabilities: [String]
    public var maxClipboardBytes: Int

    public init(
        deviceId: LowercaseUUID = LowercaseUUID(),
        deviceName: String = "Macroid Host",
        appVersion: String = "0.1.0",
        capabilities: [String] = DeviceHello.v11Capabilities,
        maxClipboardBytes: Int = MacroidConstants.maxClipboardBytes
    ) {
        self.deviceId = deviceId
        self.deviceName = deviceName
        self.appVersion = appVersion
        self.capabilities = capabilities
        self.maxClipboardBytes = maxClipboardBytes
    }

    public var hello: DeviceHello {
        DeviceHello(
            deviceId: deviceId,
            deviceName: deviceName,
            platform: .macos,
            appVersion: appVersion,
            protocolVersion: MacroidConstants.protocolVersion,
            capabilities: capabilities,
            limits: DeviceHello.Limits(
                maxClipboardBytes: maxClipboardBytes,
                maxClipboardHtmlBytes: MacroidConstants.maxClipboardHtmlBytes,
                maxClipboardImageBytes: MacroidConstants.maxClipboardImageBytes,
                maxClipboardImageDimension: MacroidConstants.maxClipboardImageDimension
            )
        )
    }
}

/// Bind + runtime knobs for the Tailscale HTTP/WebSocket host.
public struct TransportConfiguration: Sendable {
    /// Local address the listener binds to. Production: CGNAT or Tailscale ULA.
    public var bindAddress: String
    /// TCP port. `0` asks the OS for an ephemeral port (tests).
    public var port: UInt16
    /// When true, `127.0.0.1` / `::1` bind and loopback sources are allowed.
    /// Production configs MUST leave this false.
    public var allowLoopback: Bool
    /// Host placed in pairing `wsUrl` / QR. Must be a Tailscale host.
    public var advertisedHost: String
    public var identity: HostIdentity
    public var pairingCodeTTL: TimeInterval
    public var pairingRateLimitWindow: TimeInterval
    public var pairingMaxAttempts: Int
    public var heartbeatInterval: TimeInterval
    public var heartbeatTimeout: TimeInterval
    public var helloTimeout: TimeInterval
    public var maxFrameBytes: Int
    public var maxHTTPHeaderBytes: Int
    public var maxHTTPBodyBytes: Int
    public var httpReadTimeout: TimeInterval
    public var maxConcurrentConnections: Int

    public init(
        bindAddress: String,
        port: UInt16 = UInt16(MacroidConstants.defaultPort),
        allowLoopback: Bool = false,
        advertisedHost: String,
        identity: HostIdentity = HostIdentity(),
        pairingCodeTTL: TimeInterval = MacroidConstants.pairingTTLSeconds,
        pairingRateLimitWindow: TimeInterval = MacroidConstants.pairingTTLSeconds,
        pairingMaxAttempts: Int = MacroidConstants.pairingMaxAttempts,
        heartbeatInterval: TimeInterval = MacroidConstants.heartbeatIntervalSeconds,
        heartbeatTimeout: TimeInterval = MacroidConstants.heartbeatTimeoutSeconds,
        helloTimeout: TimeInterval = 10,
        maxFrameBytes: Int = MacroidConstants.maxFrameBytes,
        maxHTTPHeaderBytes: Int = 16_384,
        maxHTTPBodyBytes: Int = 16_384,
        httpReadTimeout: TimeInterval = 10,
        maxConcurrentConnections: Int = MacroidConstants.maxConcurrentConnections
    ) {
        self.bindAddress = bindAddress
        self.port = port
        self.allowLoopback = allowLoopback
        self.advertisedHost = advertisedHost
        self.identity = identity
        self.pairingCodeTTL = pairingCodeTTL
        self.pairingRateLimitWindow = pairingRateLimitWindow
        self.pairingMaxAttempts = pairingMaxAttempts
        self.heartbeatInterval = heartbeatInterval
        self.heartbeatTimeout = heartbeatTimeout
        self.helloTimeout = helloTimeout
        self.maxFrameBytes = maxFrameBytes
        self.maxHTTPHeaderBytes = maxHTTPHeaderBytes
        self.maxHTTPBodyBytes = maxHTTPBodyBytes
        self.httpReadTimeout = httpReadTimeout
        self.maxConcurrentConnections = max(1, maxConcurrentConnections)
    }

    /// Production bind: Tailscale CGNAT or ULA only. Never `0.0.0.0`.
    public static func production(
        bindAddress: String,
        advertisedHost: String,
        identity: HostIdentity = HostIdentity(),
        port: UInt16 = UInt16(MacroidConstants.defaultPort)
    ) throws -> TransportConfiguration {
        let configuration = TransportConfiguration(
            bindAddress: bindAddress,
            port: port,
            allowLoopback: false,
            advertisedHost: advertisedHost,
            identity: identity
        )
        try configuration.validate()
        return configuration
    }

    /// Test-only loopback bind. Rejected unless `allowLoopback` stays true.
    public static func loopbackForTesting(
        advertisedHost: String = "my-mac.tailnet.ts.net",
        identity: HostIdentity = HostIdentity(),
        port: UInt16 = 0
    ) -> TransportConfiguration {
        TransportConfiguration(
            bindAddress: "127.0.0.1",
            port: port,
            allowLoopback: true,
            advertisedHost: advertisedHost,
            identity: identity
        )
    }

    public func validate() throws {
        if bindAddress == "0.0.0.0" || bindAddress == "::" || bindAddress == "*" {
            throw TransportError.notOnTailnet(bindAddress)
        }
        guard TransportBindPolicy.isAllowedBindAddress(bindAddress, allowLoopback: allowLoopback) else {
            throw TransportError.notOnTailnet(bindAddress)
        }
        guard TailscaleHost.isTailscaleHost(advertisedHost) else {
            throw TransportError.notOnTailnet(advertisedHost)
        }
    }

    public var advertisedPort: Int {
        Int(port == 0 ? UInt16(MacroidConstants.defaultPort) : port)
    }

    public func websocketURL(port boundPort: Int) -> String {
        let host = TailscaleHost.urlHost(advertisedHost)
        return "ws://\(host):\(boundPort)\(MacroidConstants.wsPath)"
    }
}
