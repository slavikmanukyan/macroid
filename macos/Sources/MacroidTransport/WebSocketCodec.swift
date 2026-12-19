import Foundation
import MacroidProtocol

enum WebSocketOpcode: UInt8 {
    case continuation = 0x0
    case text = 0x1
    case binary = 0x2
    case close = 0x8
    case ping = 0x9
    case pong = 0xA
}

enum WebSocketCloseCode {
    static let normal: UInt16 = 1000
    static let protocolError: UInt16 = 4400
    static let unauthorized: UInt16 = 4401
    static let capabilityMismatch: UInt16 = 4403
    static let heartbeatTimeout: UInt16 = 4408
    static let frameTooLarge: UInt16 = 4420
}

struct WebSocketFrame: Sendable {
    var fin: Bool
    var opcode: WebSocketOpcode
    var payload: Data
}

enum WebSocketCodecError: Error {
    case incomplete
    case protocolError
    case frameTooLarge
    case unmaskedClientFrame
}

enum WebSocketCodec {
    /// Parse one frame from `buffer`. Returns nil when more bytes are needed.
    static func parseFrame(
        from buffer: Data,
        maxFrameBytes: Int,
        requireMask: Bool
    ) throws -> (WebSocketFrame, Int)? {
        let bytes = [UInt8](buffer)
        guard bytes.count >= 2 else { return nil }
        let b0 = bytes[0]
        let b1 = bytes[1]
        let fin = (b0 & 0x80) != 0
        let opcodeRaw = b0 & 0x0F
        guard let opcode = WebSocketOpcode(rawValue: opcodeRaw) else {
            throw WebSocketCodecError.protocolError
        }
        let masked = (b1 & 0x80) != 0
        if requireMask && !masked {
            throw WebSocketCodecError.unmaskedClientFrame
        }
        var length = Int(b1 & 0x7F)
        var offset = 2
        if length == 126 {
            guard bytes.count >= 4 else { return nil }
            length = Int(bytes[2]) << 8 | Int(bytes[3])
            offset = 4
        } else if length == 127 {
            guard bytes.count >= 10 else { return nil }
            var value: UInt64 = 0
            for i in 0..<8 {
                value = (value << 8) | UInt64(bytes[2 + i])
            }
            if value > UInt64(maxFrameBytes) {
                throw WebSocketCodecError.frameTooLarge
            }
            length = Int(value)
            offset = 10
        }
        if length > maxFrameBytes {
            throw WebSocketCodecError.frameTooLarge
        }
        if opcode == .close || opcode == .ping || opcode == .pong {
            if !fin || length > 125 {
                throw WebSocketCodecError.protocolError
            }
        }
        var maskKey: [UInt8] = []
        if masked {
            guard bytes.count >= offset + 4 else { return nil }
            maskKey = [
                bytes[offset],
                bytes[offset + 1],
                bytes[offset + 2],
                bytes[offset + 3]
            ]
            offset += 4
        }
        guard bytes.count >= offset + length else { return nil }
        var payload = Data(bytes[offset..<(offset + length)])
        if masked {
            for i in 0..<payload.count {
                payload[i] ^= maskKey[i % 4]
            }
        }
        return (WebSocketFrame(fin: fin, opcode: opcode, payload: payload), offset + length)
    }

    static func encode(opcode: WebSocketOpcode, payload: Data, mask: Bool = false) -> Data {
        var frame = Data()
        frame.append(0x80 | opcode.rawValue)
        let length = payload.count
        let maskBit: UInt8 = mask ? 0x80 : 0x00
        if length < 126 {
            frame.append(maskBit | UInt8(length))
        } else if length <= 0xFFFF {
            frame.append(maskBit | 126)
            frame.append(UInt8((length >> 8) & 0xFF))
            frame.append(UInt8(length & 0xFF))
        } else {
            frame.append(maskBit | 127)
            var value = UInt64(length).bigEndian
            withUnsafeBytes(of: &value) { frame.append(contentsOf: $0) }
        }
        if mask {
            let key = SecureRandom.bytes(4)
            frame.append(contentsOf: key)
            var masked = payload
            for i in 0..<masked.count {
                masked[i] ^= key[i % 4]
            }
            frame.append(masked)
        } else {
            frame.append(payload)
        }
        return frame
    }

    static func encodeText(_ text: String) -> Data {
        encode(opcode: .text, payload: Data(text.utf8))
    }

    static func encodeClose(code: UInt16, reason: String = "") -> Data {
        var payload = Data()
        payload.append(UInt8((code >> 8) & 0xFF))
        payload.append(UInt8(code & 0xFF))
        payload.append(Data(reason.utf8))
        return encode(opcode: .close, payload: payload)
    }

    static func closeCode(from payload: Data) -> UInt16? {
        guard payload.count >= 2 else { return nil }
        let bytes = [UInt8](payload)
        return UInt16(bytes[0]) << 8 | UInt16(bytes[1])
    }
}

/// Assembles fragmented text messages and enforces `maxFrameBytes`.
struct WebSocketAssembler {
    var maxFrameBytes: Int
    private var pendingOpcode: WebSocketOpcode?
    private var pending = Data()

    init(maxFrameBytes: Int = MacroidConstants.maxFrameBytes) {
        self.maxFrameBytes = maxFrameBytes
    }

    enum Event {
        case text(Data)
        case binary
        case ping(Data)
        case pong(Data)
        case close(UInt16?)
        case needMore
    }

    mutating func push(_ frame: WebSocketFrame) throws -> Event {
        switch frame.opcode {
        case .ping:
            return .ping(frame.payload)
        case .pong:
            return .pong(frame.payload)
        case .close:
            return .close(WebSocketCodec.closeCode(from: frame.payload))
        case .binary:
            return .binary
        case .text:
            if pendingOpcode != nil {
                throw WebSocketCodecError.protocolError
            }
            if frame.fin {
                if frame.payload.count > maxFrameBytes {
                    throw WebSocketCodecError.frameTooLarge
                }
                return .text(frame.payload)
            }
            pendingOpcode = .text
            pending = frame.payload
            if pending.count > maxFrameBytes {
                throw WebSocketCodecError.frameTooLarge
            }
            return .needMore
        case .continuation:
            guard pendingOpcode == .text else {
                throw WebSocketCodecError.protocolError
            }
            pending.append(frame.payload)
            if pending.count > maxFrameBytes {
                throw WebSocketCodecError.frameTooLarge
            }
            if frame.fin {
                let message = pending
                pending = Data()
                pendingOpcode = nil
                return .text(message)
            }
            return .needMore
        }
    }
}
