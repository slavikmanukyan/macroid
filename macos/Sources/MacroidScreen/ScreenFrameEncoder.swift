import CoreGraphics
import Foundation
import ImageIO
import MacroidProtocol
import UniformTypeIdentifiers

struct EncodedScreenJPEG: Equatable {
    var data: Data
    var width: Int
    var height: Int
}

enum ScreenFrameEncoder {
    static func scaledSize(width: Int, height: Int, maxWidth: Int, maxHeight: Int) -> (Int, Int) {
        let sourceWidth = max(1, width)
        let sourceHeight = max(1, height)
        let widthScale = Double(maxWidth) / Double(sourceWidth)
        let heightScale = Double(maxHeight) / Double(sourceHeight)
        let scale = min(1, widthScale, heightScale)
        return (
            max(1, Int((Double(sourceWidth) * scale).rounded())),
            max(1, Int((Double(sourceHeight) * scale).rounded()))
        )
    }

    static func jpeg(from image: CGImage, quality: Int, maxBytes: Int = MacroidConstants.maxScreenFrameBytes) throws -> EncodedScreenJPEG {
        var current = image
        let startQuality = min(80, max(20, quality))
        var currentQuality = startQuality
        while true {
            let data = try encode(current, quality: currentQuality)
            if data.count <= maxBytes {
                return EncodedScreenJPEG(data: data, width: current.width, height: current.height)
            }
            if currentQuality > 30 {
                currentQuality -= 10
                continue
            }
            let nextWidth = max(1, current.width * 3 / 4)
            let nextHeight = max(1, current.height * 3 / 4)
            guard nextWidth < current.width || nextHeight < current.height,
                  let scaled = resize(current, width: nextWidth, height: nextHeight)
            else {
                throw ScreenCaptureError.encodeFailed
            }
            current = scaled
            currentQuality = startQuality
        }
    }

    private static func encode(_ image: CGImage, quality: Int) throws -> Data {
        let data = NSMutableData()
        guard let destination = CGImageDestinationCreateWithData(
            data,
            UTType.jpeg.identifier as CFString,
            1,
            nil
        ) else {
            throw ScreenCaptureError.encodeFailed
        }
        let options: [CFString: Any] = [
            kCGImageDestinationLossyCompressionQuality: Double(quality) / 100.0
        ]
        CGImageDestinationAddImage(destination, image, options as CFDictionary)
        guard CGImageDestinationFinalize(destination) else {
            throw ScreenCaptureError.encodeFailed
        }
        return data as Data
    }

    private static func resize(_ image: CGImage, width: Int, height: Int) -> CGImage? {
        let colorSpace = image.colorSpace ?? CGColorSpaceCreateDeviceRGB()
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
        context.interpolationQuality = .medium
        context.draw(image, in: CGRect(x: 0, y: 0, width: width, height: height))
        return context.makeImage()
    }
}
