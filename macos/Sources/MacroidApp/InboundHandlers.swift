import Foundation
import MacroidProtocol

/// Decodes typed payloads from an untyped envelope without touching transport internals.
enum EnvelopePayload: Sendable {
    static func decode<T: Decodable>(_ type: T.Type, from envelope: AnyEnvelope) throws -> T {
        let data = try MacroidJSON.encode(envelope.payload)
        return try MacroidJSON.decode(type, from: data)
    }

    static func encode<T: Encodable>(_ value: T) throws -> JSONValue {
        let data = try MacroidJSON.encode(value)
        return try MacroidJSON.decode(JSONValue.self, from: data)
    }
}

/// Namespace handler registered on the host `MessageRouter`.
final class NamespaceHandler: MessageHandling, @unchecked Sendable {
    let namespace: String
    private let onEnvelope: @Sendable (AnyEnvelope) async -> Void

    init(namespace: String, onEnvelope: @escaping @Sendable (AnyEnvelope) async -> Void) {
        self.namespace = namespace
        self.onEnvelope = onEnvelope
    }

    func handle(_ envelope: AnyEnvelope) async {
        await onEnvelope(envelope)
    }
}
