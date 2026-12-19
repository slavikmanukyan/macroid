import Foundation

/// Caps JSON nesting so a hostile peer cannot overflow the decoder stack.
public enum JSONLimits: Sendable {
    public static let maxDepth = 32

    public static func assertSafe(_ data: Data, maxDepth: Int = maxDepth) throws {
        guard measuredDepth(of: data) <= maxDepth else {
            throw MacroidProtocolError.payloadTooLarge
        }
    }

    public static func assertSafe(_ text: String, maxDepth: Int = maxDepth) throws {
        try assertSafe(Data(text.utf8), maxDepth: maxDepth)
    }

    /// Returns nesting depth. Invalid UTF-8 or truncated JSON yields a depth
    /// above `maxDepth` only when the scanned braces already exceed the cap;
    /// otherwise the subsequent decoder rejects the payload.
    public static func measuredDepth(of data: Data) -> Int {
        let bytes = [UInt8](data)
        var depth = 0
        var maxSeen = 0
        var inString = false
        var escape = false
        for byte in bytes {
            if inString {
                if escape {
                    escape = false
                    continue
                }
                if byte == 0x5C { // \
                    escape = true
                    continue
                }
                if byte == 0x22 { // "
                    inString = false
                }
                continue
            }
            switch byte {
            case 0x22:
                inString = true
            case 0x7B, 0x5B: // { [
                depth += 1
                if depth > maxSeen { maxSeen = depth }
            case 0x7D, 0x5D: // } ]
                if depth > 0 { depth -= 1 }
            default:
                break
            }
        }
        return maxSeen
    }
}
