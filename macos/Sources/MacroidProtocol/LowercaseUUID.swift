import Foundation

/// UUID that round-trips as lowercase 8-4-4-4-12, matching `protocol/schemas`.
public struct LowercaseUUID: Hashable, Sendable, Codable, CustomStringConvertible {
    public let raw: UUID

    public init(_ raw: UUID = UUID()) {
        self.raw = raw
    }

    public init?(string: String) {
        guard string == string.lowercased(), let uuid = UUID(uuidString: string) else {
            return nil
        }
        self.raw = uuid
    }

    public var description: String { raw.uuidString.lowercased() }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        let string = try container.decode(String.self)
        guard let parsed = LowercaseUUID(string: string) else {
            throw MacroidProtocolError.invalidUUID(string)
        }
        self = parsed
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(description)
    }
}

public enum MacroidProtocolError: Error, Equatable, Sendable {
    case invalidUUID(String)
    case invalidTimestamp(String)
    case hashMismatch
    case byteLengthMismatch
    case payloadTooLarge
    case unsupportedMime(String)
}
