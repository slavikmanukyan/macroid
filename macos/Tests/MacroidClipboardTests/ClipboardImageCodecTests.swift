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
        let bomb = pngClaiming(width: 20_000, height: 20_000)
        XCTAssertEqual(ClipboardImageCodec.dimensions(of: bomb, mimeType: "image/png")?.width, 20_000)
        XCTAssertNil(
            ClipboardImageCodec().prepare(
                data: bomb,
                mimeType: "image/png",
                maxBytes: MacroidConstants.maxClipboardImageBytes,
                maxDimension: MacroidConstants.maxClipboardImageDimension
            )
        )
    }

    /// Minimal PNG whose IHDR claims huge dimensions without a bitmap payload.
    private func pngClaiming(width: UInt32, height: UInt32) -> Data {
        var data = Data([0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A])
        var ihdr = Data()
        ihdr.append(contentsOf: [
            UInt8((width >> 24) & 0xFF), UInt8((width >> 16) & 0xFF),
            UInt8((width >> 8) & 0xFF), UInt8(width & 0xFF),
            UInt8((height >> 24) & 0xFF), UInt8((height >> 16) & 0xFF),
            UInt8((height >> 8) & 0xFF), UInt8(height & 0xFF),
            8, 2, 0, 0, 0
        ])
        data.append(chunk(type: "IHDR", payload: ihdr))
        data.append(chunk(type: "IEND", payload: Data()))
        return data
    }

    private func chunk(type: String, payload: Data) -> Data {
        var body = Data(type.utf8)
        body.append(payload)
        var out = Data()
        var length = UInt32(payload.count).bigEndian
        withUnsafeBytes(of: &length) { out.append(contentsOf: $0) }
        out.append(body)
        var crc = crc32(body).bigEndian
        withUnsafeBytes(of: &crc) { out.append(contentsOf: $0) }
        return out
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
}
