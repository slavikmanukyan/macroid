import Foundation
import MacroidProtocol
import MacroidTransport

/// Builds a Tailscale-bound host after discovery reports a bind address.
protocol HostBuilding: Sendable {
    func makeHost(
        bindAddress: String,
        advertisedHost: String,
        port: Int,
        identity: HostIdentity
    ) throws -> MacroidServer
}

/// Production host: Keychain-backed tokens, Tailscale bind, no loopback.
struct LiveHostBuilder: HostBuilding {
    let tokenStore: MacroidTransport.KeychainTokenStore

    init(tokenStore: MacroidTransport.KeychainTokenStore = MacroidTransport.KeychainTokenStore()) {
        self.tokenStore = tokenStore
    }

    func makeHost(
        bindAddress: String,
        advertisedHost: String,
        port: Int,
        identity: HostIdentity
    ) throws -> MacroidServer {
        let configuration = try TransportConfiguration.production(
            bindAddress: bindAddress,
            advertisedHost: advertisedHost,
            identity: identity,
            port: UInt16(clamping: port)
        )
        return try MacroidServer(
            configuration: configuration,
            tokenStore: tokenStore
        )
    }
}

/// Loopback host for integration tests. Tokens stay in memory.
struct LoopbackHostBuilder: HostBuilding {
    let tokenStore: MacroidTransport.InMemoryTokenStore

    init(tokenStore: MacroidTransport.InMemoryTokenStore = MacroidTransport.InMemoryTokenStore()) {
        self.tokenStore = tokenStore
    }

    func makeHost(
        bindAddress: String,
        advertisedHost: String,
        port: Int,
        identity: HostIdentity
    ) throws -> MacroidServer {
        var configuration = TransportConfiguration.loopbackForTesting(
            advertisedHost: advertisedHost,
            identity: identity,
            port: UInt16(clamping: port)
        )
        configuration.bindAddress = bindAddress == "127.0.0.1" ? bindAddress : "127.0.0.1"
        return try MacroidServer(
            configuration: configuration,
            tokenStore: tokenStore
        )
    }
}

/// App-side token store used when the live host owns Keychain persistence.
final class HostOwnedTokenStore: TokenStoring, @unchecked Sendable {
    func save(token: DeviceToken, for deviceId: String) throws {}
    func token(for deviceId: String) throws -> DeviceToken? { nil }
    func delete(deviceId: String) throws {}
    func allDeviceIds() throws -> [String] { [] }
}
