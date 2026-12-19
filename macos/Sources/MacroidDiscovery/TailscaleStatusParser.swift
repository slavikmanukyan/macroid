import Foundation
import MacroidProtocol

/// Decodes `tailscale status --json` into discovery models.
public enum TailscaleStatusParser: Sendable {
    public static func parse(_ data: Data) throws -> TailscaleStatusSnapshot {
        let decoded: TailscaleStatusDocument
        do {
            decoded = try JSONDecoder().decode(TailscaleStatusDocument.self, from: data)
        } catch {
            throw DiscoveryError.jsonDecodeFailed
        }

        if let state = decoded.backendState, !state.isEmpty, state != "Running" {
            throw DiscoveryError.tailscaleNotRunning
        }

        guard let selfNode = decoded.`self` else {
            throw DiscoveryError.notOnTailnet
        }

        let local = makeSelf(from: selfNode)
        if local.preferredPairingHost == nil {
            throw DiscoveryError.notOnTailnet
        }

        let peers = (decoded.peer ?? [:]).map { key, node in
            makePeer(from: node, fallbackID: key)
        }.sorted { lhs, rhs in
            if lhs.hostname != rhs.hostname { return lhs.hostname < rhs.hostname }
            return lhs.id < rhs.id
        }

        return TailscaleStatusSnapshot(
            backendState: decoded.backendState,
            selfNode: local,
            peers: peers
        )
    }

    private static func makeSelf(from node: TailscaleStatusNode) -> TailscaleSelf {
        TailscaleSelf(
            hostname: node.hostName ?? "",
            dnsName: TailscaleAddresses.normalizedDNSName(node.dnsName ?? ""),
            tailscaleIPs: TailscaleAddresses.sanitizedTailscaleIPs(node.tailscaleIPs ?? []),
            online: node.online ?? false
        )
    }

    private static func makePeer(from node: TailscaleStatusNode, fallbackID: String) -> TailscalePeer {
        let resolvedID: String
        if let id = node.id, !id.isEmpty {
            resolvedID = id
        } else if let publicKey = node.publicKey, !publicKey.isEmpty {
            resolvedID = publicKey
        } else {
            resolvedID = fallbackID
        }
        return TailscalePeer(
            id: resolvedID,
            hostname: node.hostName ?? "",
            dnsName: TailscaleAddresses.normalizedDNSName(node.dnsName ?? ""),
            tailscaleIPs: TailscaleAddresses.sanitizedTailscaleIPs(node.tailscaleIPs ?? []),
            online: node.online ?? false,
            os: node.os
        )
    }
}

/// Subset of `tailscale status --json`. Unknown keys are ignored.
struct TailscaleStatusDocument: Decodable, Sendable {
    var backendState: String?
    var `self`: TailscaleStatusNode?
    var peer: [String: TailscaleStatusNode]?

    enum CodingKeys: String, CodingKey {
        case backendState = "BackendState"
        case `self` = "Self"
        case peer = "Peer"
    }
}

struct TailscaleStatusNode: Decodable, Sendable {
    var id: String?
    var publicKey: String?
    var hostName: String?
    var dnsName: String?
    var os: String?
    var tailscaleIPs: [String]?
    var online: Bool?

    enum CodingKeys: String, CodingKey {
        case id = "ID"
        case publicKey = "PublicKey"
        case hostName = "HostName"
        case dnsName = "DNSName"
        case os = "OS"
        case tailscaleIPs = "TailscaleIPs"
        case online = "Online"
    }
}
