import XCTest
import MacroidProtocol
@testable import MacroidClipboard

final class ClipboardImageCodecTests: XCTestCase {
    private let png = Data(base64Encoded: "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg==")!

    func testPrepareKeepsInCapPngBytes() {
        let prepared = ClipboardImageCodec().prepare(
            data: png,
            mimeType: "image/png",
            maxBytes: MacroidConstants.maxClipboardImageBytes,
            maxDimension: MacroidConstants.maxClipboardImageDimension
        )
        XCTAssertEqual(prepared?.data, png)
        XCTAssertEqual(prepared?.width, 1)
        XCTAssertEqual(prepared?.height, 1)
        XCTAssertEqual(prepared?.mimeType, "image/png")
    }

    func testPixelDimensionPreCheckRejectsDecompressionBomb() {
        // Valid 1-row PNG whose IHDR width exceeds the source-dimension cap.
        // ImageIO can read the size without allocating a 20k×20k bitmap.
        let bomb = solidPNG(width: 20_000, height: 1)
        XCTAssertEqual(ClipboardImageCodec.dimensions(of: bomb, mimeType: "image/png")?.width, 20_000)
        XCTAssertEqual(ClipboardImageCodec.dimensions(of: bomb, mimeType: "image/png")?.height, 1)
        XCTAssertNil(
            ClipboardImageCodec().prepare(
                data: bomb,
                mimeType: "image/png",
                maxBytes: MacroidConstants.maxClipboardImageBytes,
                maxDimension: MacroidConstants.maxClipboardImageDimension
            )
        )
    }

    /// Uncompressed RGB PNG so ImageIO reports IHDR dimensions from a real file.
    private func solidPNG(width: Int, height: Int) -> Data {
        var raw = Data()
        raw.reserveCapacity(height * (1 + width * 3))
        for _ in 0..<height {
            raw.append(0)
            raw.append(Data(count: width * 3))
        }
        var ihdr = Data()
        appendUInt32(&ihdr, UInt32(width))
        appendUInt32(&ihdr, UInt32(height))
        ihdr.append(contentsOf: [8, 2, 0, 0, 0])

        var data = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])
        data.append(chunk(type: "IHDR", payload: ihdr))
        data.append(chunk(type: "IDAT", payload: zlibStored(raw)))
        data.append(chunk(type: "IEND", payload: Data()))
        return data
    }

    private func zlibStored(_ data: Data) -> Data {
        var out = Data([0x78, 0x01])
        let bytes = [UInt8](data)
        var offset = 0
        if bytes.isEmpty {
            out.append(contentsOf: [0x01, 0x00, 0x00, 0xFF, 0xFF])
        }
        while offset < bytes.count {
            let end = min(offset + 65_535, bytes.count)
            let last = end == bytes.count
            out.append(last ? 0x01 : 0x00)
            let length = UInt16(end - offset)
            out.append(UInt8(length & 0xFF))
            out.append(UInt8(length >> 8))
            let nlen = ~length
            out.append(UInt8(nlen & 0xFF))
            out.append(UInt8(nlen >> 8))
            out.append(contentsOf: bytes[offset..<end])
            offset = end
        }
        appendUInt32(&out, adler32(data))
        return out
    }

    private func chunk(type: String, payload: Data) -> Data {
        var body = Data(type.utf8)
        body.append(payload)
        var out = Data()
        appendUInt32(&out, UInt32(payload.count))
        out.append(body)
        appendUInt32(&out, crc32(body))
        return out
    }

    private func appendUInt32(_ data: inout Data, _ value: UInt32) {
        var be = value.bigEndian
        withUnsafeBytes(of: &be) { data.append(contentsOf: $0) }
    }

    private func crc32(_ data: Data) -> UInt32 {
        var crc: UInt32 = 0xFFFF_FFFF
        for byte in data {
            crc ^= UInt32(byte)
            for _ in 0..<8 {
                crc = (crc & 1) == 1 ? (crc >> 1) ^ 0xEDB8_8320 : crc >> 1
            }
        }
        return crc ^ 0xFFFF_FFFF
    }

    private func adler32(_ data: Data) -> UInt32 {
        var s1: UInt32 = 1
        var s2: UInt32 = 0
        for byte in data {
            s1 = (s1 + UInt32(byte)) % 65_521
            s2 = (s2 + s1) % 65_521
        }
        return (s2 << 16) | s1
    }
}
