import Foundation

/// v1 WebSocket message envelope. `Payload` is a typed Codable body.
public struct Envelope<Payload: Codable>: Codable, Sendable where Payload: Sendable {
    public var version: Int
    public var id: LowercaseUUID
    public var type: MessageType
    public var timestamp: Date
    public var sourceDeviceId: LowercaseUUID
    public var payload: Payload

    public init(
        version: Int = MacroidConstants.protocolVersion,
        id: LowercaseUUID = LowercaseUUID(),
        type: MessageType,
        timestamp: Date = Date(),
        sourceDeviceId: LowercaseUUID,
        payload: Payload
    ) {
        self.version = version
        self.id = id
        self.type = type
        self.timestamp = timestamp
        self.sourceDeviceId = sourceDeviceId
        self.payload = payload
    }
}

/// Untyped envelope used when the `type` is inspected before decoding `payload`.
public struct AnyEnvelope: Codable, Sendable {
    public var version: Int
    public var id: LowercaseUUID
    public var type: MessageType
    public var timestamp: Date
    public var sourceDeviceId: LowercaseUUID
    public var payload: JSONValue

    private static let allowedKeys: Set<String> = [
        "version", "id", "type", "timestamp", "sourceDeviceId", "payload"
    ]

    public init(
        version: Int = MacroidConstants.protocolVersion,
        id: LowercaseUUID = LowercaseUUID(),
        type: MessageType,
        timestamp: Date = Date(),
        sourceDeviceId: LowercaseUUID,
        payload: JSONValue
    ) {
        self.version = version
        self.id = id
        self.type = type
        self.timestamp = timestamp
        self.sourceDeviceId = sourceDeviceId
        self.payload = payload
    }

    public init(from decoder: Decoder) throws {
        let raw = try decoder.singleValueContainer()
        if let object = try? raw.decode([String: JSONValue].self) {
            let unknown = Set(object.keys).subtracting(Self.allowedKeys)
            if !unknown.isEmpty {
                throw DecodingError.dataCorrupted(
                    DecodingError.Context(
                        codingPath: decoder.codingPath,
                        debugDescription: "Unknown envelope fields: \(unknown.sorted())"
                    )
                )
            }
        }
        let container = try decoder.container(keyedBy: CodingKeys.self)
        version = try container.decode(Int.self, forKey: .version)
        id = try container.decode(LowercaseUUID.self, forKey: .id)
        type = try container.decode(MessageType.self, forKey: .type)
        timestamp = try container.decode(Date.self, forKey: .timestamp)
        sourceDeviceId = try container.decode(LowercaseUUID.self, forKey: .sourceDeviceId)
        payload = try container.decode(JSONValue.self, forKey: .payload)
    }

    private enum CodingKeys: String, CodingKey {
        case version, id, type, timestamp, sourceDeviceId, payload
    }
}
