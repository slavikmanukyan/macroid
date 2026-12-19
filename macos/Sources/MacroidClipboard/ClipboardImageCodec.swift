import Foundation
import MacroidProtocol

#if os(macOS)
import CoreGraphics
import ImageIO
#endif

/// Prepared clipboard image after size/dimension caps.
public struct PreparedClipboardImage: Equatable, Sendable {
    public var data: Data
    public var mimeType: String
    public var width: Int
    public var height: Int
    public var sha256: String

    public init(data: Data, mimeType: String, width: Int, height: Int, sha256: String) {
        self.data = data
        self.mimeType = mimeType
        self.width = width
        self.height = height
        self.sha256 = sha256
    }
}

public protocol ClipboardImagePreparing: Sendable {
    func prepare(
        data: Data,
        mimeType: String,
        maxBytes: Int,
        maxDimension: Int
    ) -> PreparedClipboardImage?
}

/// Downscales and re-encodes pasteboard images so they fit protocol caps.
/// Decoding uses ImageIO so work stays off AppKit and pixel dimensions are
/// checked before a full bitmap is created.
public struct ClipboardImageCodec: ClipboardImagePreparing {
    /// Hard ceiling on source pixels before any decode. Larger claims are treated
    /// as decompression bombs and rejected.
    public static let maxSourceDimension = 16_384

    public init() {}

    public func prepare(
        data: Data,
        mimeType: String,
        maxBytes: Int = MacroidConstants.maxClipboardImageBytes,
        maxDimension: Int = MacroidConstants.maxClipboardImageDimension
    ) -> PreparedClipboardImage? {
        #if os(macOS)
        return prepareOnMac(data: data, mimeType: mimeType, maxBytes: maxBytes, maxDimension: maxDimension)
        #else
        return prepareFallback(data: data, mimeType: mimeType, maxBytes: maxBytes)
        #endif
    }

    public static func detectMime(_ data: Data) -> String? {
        if data.count >= 8,
           data[data.startIndex] == 0x89,
           data[data.startIndex + 1] == 0x50,
           data[data.startIndex + 2] == 0x4E,
           data[data.startIndex + 3] == 0x47 {
            return "image/png"
        }
        if data.count >= 3,
           data[data.startIndex] == 0xFF,
           data[data.startIndex + 1] == 0xD8,
           data[data.startIndex + 2] == 0xFF {
            return "image/jpeg"
        }
        return nil
    }

    public static func dimensions(of data: Data, mimeType: String) -> (width: Int, height: Int)? {
        #if os(macOS)
        _ = mimeType
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else {
            return nil
        }
        return pixelSize(of: source)
        #else
        _ = mimeType
        return data.isEmpty ? nil : (1, 1)
        #endif
    }

    #if os(macOS)
    private func prepareOnMac(
        data: Data,
        mimeType: String,
        maxBytes: Int,
        maxDimension: Int
    ) -> PreparedClipboardImage? {
        guard let source = CGImageSourceCreateWithData(data as CFData, [kCGImageSourceShouldCache: false] as CFDictionary) else {
            return nil
        }
        guard let size = Self.pixelSize(of: source) else { return nil }
        var width = size.width
        var height = size.height
        guard width <= Self.maxSourceDimension, height <= Self.maxSourceDimension else {
            return nil
        }

        if let detected = Self.detectMime(data),
           detected == mimeType || mimeType == "image/png" || mimeType == "image/jpeg",
           data.count <= maxBytes,
           width <= maxDimension,
           height <= maxDimension,
           detected == "image/png" || detected == "image/jpeg" {
            return PreparedClipboardImage(
                data: data,
                mimeType: detected,
                width: width,
                height: height,
                sha256: ClipboardDigest.sha256(of: data)
            )
        }

        let longest = max(width, height)
        var targetLongest = min(longest, maxDimension)
        guard var image = thumbnail(source, maxPixel: targetLongest) else { return nil }
        width = image.width
        height = image.height

        let preferPNG = mimeType == "image/png"
        if preferPNG, let png = encode(image, jpeg: false), png.count <= maxBytes {
            return PreparedClipboardImage(
                data: png,
                mimeType: "image/png",
                width: width,
                height: height,
                sha256: ClipboardDigest.sha256(of: png)
            )
        }

        var quality: CGFloat = 0.86
        while quality >= 0.4 {
            if let jpeg = encode(image, jpeg: true, quality: quality), jpeg.count <= maxBytes {
                return PreparedClipboardImage(
                    data: jpeg,
                    mimeType: "image/jpeg",
                    width: width,
                    height: height,
                    sha256: ClipboardDigest.sha256(of: jpeg)
                )
            }
            quality -= 0.12
        }

        while targetLongest > 32 {
            targetLongest = max(1, targetLongest * 3 / 4)
            guard let next = thumbnail(source, maxPixel: targetLongest) else { break }
            image = next
            width = image.width
            height = image.height
            if let jpeg = encode(image, jpeg: true, quality: 0.7), jpeg.count <= maxBytes {
                return PreparedClipboardImage(
                    data: jpeg,
                    mimeType: "image/jpeg",
                    width: width,
                    height: height,
                    sha256: ClipboardDigest.sha256(of: jpeg)
                )
            }
        }
        return nil
    }

    private static func pixelSize(of source: CGImageSource) -> (width: Int, height: Int)? {
        guard let props = CGImageSourceCopyPropertiesAtIndex(source, 0, nil) as? [CFString: Any] else {
            return nil
        }
        let width = (props[kCGImagePropertyPixelWidth] as? NSNumber)?.intValue ?? 0
        let height = (props[kCGImagePropertyPixelHeight] as? NSNumber)?.intValue ?? 0
        guard width > 0, height > 0 else { return nil }
        return (width, height)
    }

    private func thumbnail(_ source: CGImageSource, maxPixel: Int) -> CGImage? {
        let options: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: max(1, maxPixel),
            kCGImageSourceShouldCache: false
        ]
        return CGImageSourceCreateThumbnailAtIndex(source, 0, options as CFDictionary)
    }

    private func encode(_ image: CGImage, jpeg: Bool, quality: CGFloat = 0.86) -> Data? {
        let data = NSMutableData()
        let type = (jpeg ? "public.jpeg" : "public.png") as CFString
        guard let destination = CGImageDestinationCreateWithData(data, type, 1, nil) else { return nil }
        var properties: [CFString: Any] = [:]
        if jpeg {
            properties[kCGImageDestinationLossyCompressionQuality] = quality
        }
        CGImageDestinationAddImage(destination, image, properties as CFDictionary)
        guard CGImageDestinationFinalize(destination) else { return nil }
        return data as Data
    }
    #endif

    private func prepareFallback(data: Data, mimeType: String, maxBytes: Int) -> PreparedClipboardImage? {
        guard mimeType == "image/png" || mimeType == "image/jpeg" else { return nil }
        guard !data.isEmpty, data.count <= maxBytes else { return nil }
        return PreparedClipboardImage(
            data: data,
            mimeType: mimeType,
            width: 1,
            height: 1,
            sha256: ClipboardDigest.sha256(of: data)
        )
    }
}
