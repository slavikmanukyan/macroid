import CoreGraphics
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
        let jpeg = try ScreenFrameEncoder.jpeg(from: image, quality: 55)
        XCTAssertTrue(jpeg.starts(with: Data([0xFF, 0xD8, 0xFF])))
        let frame = try ScreenFrame.jpeg(data: jpeg, width: 32, height: 24)
        XCTAssertEqual(try frame.decodedJPEG(), jpeg)
        XCTAssertLessThanOrEqual(jpeg.count, MacroidConstants.maxScreenFrameBytes)
    }

    private static func solidImage(width: Int, height: Int) -> CGImage? {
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
        context.setFillColor(red: 0.1, green: 0.4, blue: 0.4, alpha: 1)
        context.fill(CGRect(x: 0, y: 0, width: width, height: height))
        return context.makeImage()
    }
}
