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
}
