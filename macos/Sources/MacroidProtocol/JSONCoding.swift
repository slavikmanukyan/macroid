import Foundation

/// JSON coding aligned with Protocol v1.
///
/// Timestamps: decode fractional or whole seconds and `Z` or `+00:00`;
/// encode UTC with fractional seconds and a `Z` suffix.
///
/// Uses `Date.ISO8601FormatStyle` (a Sendable value type) so encoding is safe
/// under Swift 6 strict concurrency. Shared `ISO8601DateFormatter` instances
/// are not thread-safe.
public enum MacroidJSON {
    public static func encoder(pretty: Bool = false) -> JSONEncoder {
        let encoder = JSONEncoder()
        encoder.dateEncodingStrategy = .custom(encodeISO8601)
        encoder.outputFormatting = pretty
            ? [.sortedKeys, .prettyPrinted, .withoutEscapingSlashes]
            : [.sortedKeys, .withoutEscapingSlashes]
        return encoder
    }

    public static func decoder() -> JSONDecoder {
        let decoder = JSONDecoder()
        decoder.dateDecodingStrategy = .custom(decodeISO8601)
        return decoder
    }

    public static func encode<T: Encodable>(_ value: T) throws -> Data {
        try encoder().encode(value)
    }

    public static func decode<T: Decodable>(_ type: T.Type, from data: Data) throws -> T {
        try JSONLimits.assertSafe(data)
        return try decoder().decode(type, from: data)
    }

    public static func parseISO8601(_ string: String) -> Date? {
        if let date = try? fractionalStyle.parse(string) {
            return date
        }
        if let date = try? wholeSecondStyle.parse(string) {
            return date
        }
        // `+00:00` is equivalent to `Z` (PROTOCOL.md §4).
        if string.hasSuffix("+00:00") {
            let asZ = String(string.dropLast(6)) + "Z"
            return parseISO8601(asZ)
        }
        return nil
    }

    public static func formatISO8601(_ date: Date) -> String {
        date.formatted(fractionalStyle)
    }

    private static let fractionalStyle = Date.ISO8601FormatStyle(
        includingFractionalSeconds: true
    )

    private static let wholeSecondStyle = Date.ISO8601FormatStyle()

    private static func encodeISO8601(_ date: Date, encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(formatISO8601(date))
    }

    private static func decodeISO8601(_ decoder: Decoder) throws -> Date {
        let container = try decoder.singleValueContainer()
        let string = try container.decode(String.self)
        guard let date = parseISO8601(string) else {
            throw DecodingError.dataCorruptedError(
                in: container,
                debugDescription: "Invalid ISO-8601 timestamp: \(string)"
            )
        }
        return date
    }
}
