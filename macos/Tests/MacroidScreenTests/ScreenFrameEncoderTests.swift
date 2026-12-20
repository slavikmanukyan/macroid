import CoreGraphics
import ImageIO
import XCTest
@testable import MacroidScreen
import MacroidProtocol

final class ScreenFrameEncoderTests: XCTestCase {
    func testScaledSizeFitsInsideRequestedBounds() {
        let scaled = ScreenFrameEncoder.scaledSize(width: 2560, height: 1600, maxWidth: 1280, maxHeight: 1280)
        XCTAssertEqual(scaled.0, 1280)
        XCTAssertEqual(scaled.1, 800)
    }

    func testScaledSizeDoesNotUpscale() {
        let scaled = ScreenFrameEncoder.scaledSize(width: 800, height: 600, maxWidth: 1280, maxHeight: 1280)
        XCTAssertEqual(scaled.0, 800)
        XCTAssertEqual(scaled.1, 600)
    }

    func testJPEGEncodeProducesValidScreenFrame() throws {
        let image = try XCTUnwrap(Self.solidImage(width: 32, height: 24))
        let encoded = try ScreenFrameEncoder.jpeg(from: image, quality: 55)
        XCTAssertTrue(encoded.data.starts(with: Data([0xFF, 0xD8, 0xFF])))
        XCTAssertEqual(encoded.width, 32)
        XCTAssertEqual(encoded.height, 24)
        let frame = try ScreenFrame.jpeg(data: encoded.data, width: encoded.width, height: encoded.height)
        XCTAssertEqual(try frame.decodedJPEG(), encoded.data)
        XCTAssertLessThanOrEqual(encoded.data.count, MacroidConstants.maxScreenFrameBytes)
    }

    func testJPEGEncodeReportsSizeAfterByteCapDownscale() throws {
        let image = try XCTUnwrap(Self.noisyImage(width: 640, height: 480, noisy: true))
        let full = try ScreenFrameEncoder.jpeg(from: image, quality: 80)
        XCTAssertEqual(full.width, 640)
        XCTAssertEqual(full.height, 480)
        XCTAssertGreaterThan(full.data.count, 2_000)

        let cap = max(1_200, full.data.count / 8)
        XCTAssertLessThan(cap, full.data.count)
        let encoded = try ScreenFrameEncoder.jpeg(from: image, quality: 80, maxBytes: cap)
        XCTAssertLessThanOrEqual(encoded.data.count, cap)
        XCTAssertLessThan(encoded.width, 640)
        XCTAssertLessThan(encoded.height, 480)
        let decoded = try XCTUnwrap(Self.decodedSize(encoded.data))
        XCTAssertEqual(encoded.width, decoded.0)
        XCTAssertEqual(encoded.height, decoded.1)
        let frame = try ScreenFrame.jpeg(data: encoded.data, width: encoded.width, height: encoded.height)
        XCTAssertEqual(frame.width, decoded.0)
        XCTAssertEqual(frame.height, decoded.1)
        XCTAssertEqual(frame.byteLength, encoded.data.count)
    }

    private static func decodedSize(_ data: Data) -> (Int, Int)? {
        guard let source = CGImageSourceCreateWithData(data as CFData, nil),
              let image = CGImageSourceCreateImageAtIndex(source, 0, nil)
        else {
            return nil
        }
        return (image.width, image.height)
    }

    private static func solidImage(width: Int, height: Int) -> CGImage? {
        noisyImage(width: width, height: height, noisy: false)
    }

    private static func noisyImage(width: Int, height: Int, noisy: Bool) -> CGImage? {
        let colorSpace = CGColorSpaceCreateDeviceRGB()
        guard let context = CGContext(
            data: nil,
            width: width,
            height: height,
            bitsPerComponent: 8,
            bytesPerRow: 0,
            space: colorSpace,
            bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
        ) else {
            return nil
        }
        if noisy, let data = context.data {
            let pixels = data.bindMemory(to: UInt8.self, capacity: width * height * 4)
            for index in 0..<(width * height) {
                pixels[index * 4] = UInt8((index * 37) % 256)
                pixels[index * 4 + 1] = UInt8((index * 91) % 256)
                pixels[index * 4 + 2] = UInt8((index * 53) % 256)
                pixels[index * 4 + 3] = 255
            }
        } else {
            context.setFillColor(red: 0.1, green: 0.4, blue: 0.4, alpha: 1)
            context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        }
        return context.makeImage()
    }
}
