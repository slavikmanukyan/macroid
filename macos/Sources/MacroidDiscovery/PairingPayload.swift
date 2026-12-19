import Foundation
import MacroidProtocol

public enum PairingPayloadError: Error, Equatable, Sendable {
    case invalidURI
    case invalidJSON
    case invalidHost(String)
    case invalidPairingCode
    case invalidDeviceId
    case invalidPort
    case unsupportedVersion(Int)
}

/// Builds and parses `macroid://pair?...` URIs and pairing QR JSON using `PairingQR`.
public enum PairingPayload: Sendable {
    public static let uriScheme = "macroid"
    public static let uriHost = "pair"

    /// Pairing host for QR / deep link: MagicDNS, else CGNAT, else IPv6 ULA.
    public static func pairingHost(from selfNode: TailscaleSelf) throws -> String {
        guard let host = selfNode.preferredPairingHost else {
            throw DiscoveryError.notOnTailnet
        }
        return host
    }

    public static func makeQR(
        from selfNode: TailscaleSelf,
        pairingCode: String,
        deviceId: LowercaseUUID,
        port: Int = MacroidConstants.defaultPort,
        expiresAt: Date? = nil
    ) throws -> PairingQR {
        let payload = PairingQR(
            host: try pairingHost(from: selfNode),
            port: port,
            pairingCode: pairingCode,
            deviceId: deviceId,
            expiresAt: expiresAt
        )
        try validate(payload)
        return payload
    }

    public static func uriString(from payload: PairingQR) throws -> String {
        let payload = try canonicalized(payload)
        var components = URLComponents()
        components.scheme = uriScheme
        components.host = uriHost
        components.queryItems = [
            URLQueryItem(name: "v", value: String(payload.version)),
            URLQueryItem(name: "host", value: payload.host),
            URLQueryItem(name: "port", value: String(payload.port)),
            URLQueryItem(name: "code", value: payload.pairingCode),
            URLQueryItem(name: "deviceId", value: payload.deviceId.description)
        ]
        guard let string = components.string, !string.isEmpty else {
            throw PairingPayloadError.invalidURI
        }
        return string
    }

    public static func uri(from payload: PairingQR) throws -> URL {
        let string = try uriString(from: payload)
        guard let url = URL(string: string) else {
            throw PairingPayloadError.invalidURI
        }
        return url
    }

    public static func jsonData(from payload: PairingQR) throws -> Data {
        try MacroidJSON.encode(canonicalized(payload))
    }

    public static func parse(_ raw: String) throws -> PairingQR {
        let trimmed = raw.trimmingCharacters(in: .whitespacesAndNewlines)
        if trimmed.hasPrefix("{") {
            return try parseJSON(Data(trimmed.utf8))
        }
        guard let url = URL(string: trimmed) else {
            throw PairingPayloadError.invalidURI
        }
        return try parse(url: url)
    }

    public static func parse(url: URL) throws -> PairingQR {
        guard url.scheme?.lowercased() == uriScheme else {
            throw PairingPayloadError.invalidURI
        }
        let host = url.host?.lowercased() ?? ""
        guard host == uriHost else {
            throw PairingPayloadError.invalidURI
        }
        guard let components = URLComponents(url: url, resolvingAgainstBaseURL: false) else {
            throw PairingPayloadError.invalidURI
        }
        let items = components.queryItems ?? []
        func value(_ name: String) -> String? {
            items.first(where: { $0.name == name })?.value
        }

        guard let versionRaw = value("v"), let version = Int(versionRaw) else {
            throw PairingPayloadError.invalidURI
        }
        guard let hostValue = value("host"), !hostValue.isEmpty else {
            throw PairingPayloadError.invalidHost("")
        }
        guard let portRaw = value("port"), let port = Int(portRaw) else {
            throw PairingPayloadError.invalidPort
        }
        guard let code = value("code") else {
            throw PairingPayloadError.invalidPairingCode
        }
        guard let deviceRaw = value("deviceId"), let deviceId = LowercaseUUID(string: deviceRaw) else {
            throw PairingPayloadError.invalidDeviceId
        }

        let payload = PairingQR(
            version: version,
            host: hostValue,
            port: port,
            pairingCode: code,
            deviceId: deviceId,
            expiresAt: nil
        )
        return try canonicalized(payload)
    }

    public static func parseJSON(_ data: Data) throws -> PairingQR {
        let payload: PairingQR
        do {
            payload = try MacroidJSON.decode(PairingQR.self, from: data)
        } catch {
            throw PairingPayloadError.invalidJSON
        }
        return try canonicalized(payload)
    }

    public static func canonicalized(_ payload: PairingQR) throws -> PairingQR {
        var copy = payload
        copy.host = normalizedPairingHost(payload.host)
        try validate(copy)
        return copy
    }

    public static func validate(_ payload: PairingQR) throws {
        guard payload.version == MacroidConstants.protocolVersion else {
            throw PairingPayloadError.unsupportedVersion(payload.version)
        }
        let host = normalizedPairingHost(payload.host)
        guard TailscaleAddresses.isTailscaleHost(host) else {
            throw PairingPayloadError.invalidHost(payload.host)
        }
        guard (1...65_535).contains(payload.port) else {
            throw PairingPayloadError.invalidPort
        }
        guard isPairingCode(payload.pairingCode) else {
            throw PairingPayloadError.invalidPairingCode
        }
    }

    public static func normalizedPairingHost(_ host: String) -> String {
        let trimmed = host.trimmingCharacters(in: .whitespacesAndNewlines)
        if TailscaleAddresses.isTailscaleIPv6ULA(trimmed) || trimmed.contains(":") {
            return TailscaleHost.stripBrackets(trimmed).lowercased()
        }
        return TailscaleAddresses.normalizedDNSName(trimmed)
    }

    public static func isPairingCode(_ code: String) -> Bool {
        guard code.count == MacroidConstants.pairingCodeDigits else { return false }
        return code.unicodeScalars.allSatisfy { scalar in
            scalar.value >= 0x30 && scalar.value <= 0x39
        }
    }
}
