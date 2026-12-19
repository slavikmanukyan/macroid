import Foundation
import MacroidProtocol

#if os(macOS)
import AppKit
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
public struct ClipboardImageCodec: ClipboardImagePreparing {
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
        guard let image = NSImage(data: data) else { return nil }
        let size = image.size
        let width = Int(size.width.rounded())
        let height = Int(size.height.rounded())
        guard width > 0, height > 0 else { return nil }
        return (width, height)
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
        guard let image = NSImage(data: data) else { return nil }
        var width = max(1, Int(image.size.width.rounded()))
        var height = max(1, Int(image.size.height.rounded()))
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
        var working = image
        if longest > maxDimension {
            let scale = Double(maxDimension) / Double(longest)
            width = max(1, Int((Double(width) * scale).rounded()))
            height = max(1, Int((Double(height) * scale).rounded()))
            working = resized(image, width: width, height: height) ?? image
        }

        let preferPNG = mimeType == "image/png"
        if preferPNG, let png = encode(working, jpeg: false), png.count <= maxBytes {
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
            if let jpeg = encode(working, jpeg: true, quality: quality), jpeg.count <= maxBytes {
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

        // Last resort: shrink until the JPEG fits.
        var current = working
        var currentWidth = width
        var currentHeight = height
        while currentWidth > 32 && currentHeight > 32 {
            currentWidth = max(1, currentWidth * 3 / 4)
            currentHeight = max(1, currentHeight * 3 / 4)
            guard let next = resized(current, width: currentWidth, height: currentHeight) else { break }
            current = next
            if let jpeg = encode(current, jpeg: true, quality: 0.7), jpeg.count <= maxBytes {
                return PreparedClipboardImage(
                    data: jpeg,
                    mimeType: "image/jpeg",
                    width: currentWidth,
                    height: currentHeight,
                    sha256: ClipboardDigest.sha256(of: jpeg)
                )
            }
        }
        return nil
    }

    private func resized(_ image: NSImage, width: Int, height: Int) -> NSImage? {
        let target = NSSize(width: width, height: height)
        let output = NSImage(size: target)
        output.lockFocus()
        image.draw(
            in: NSRect(origin: .zero, size: target),
            from: NSRect(origin: .zero, size: image.size),
            operation: .copy,
            fraction: 1
        )
        output.unlockFocus()
        return output
    }

    private func encode(_ image: NSImage, jpeg: Bool, quality: CGFloat = 0.86) -> Data? {
        guard let tiff = image.tiffRepresentation,
              let rep = NSBitmapImageRep(data: tiff) else { return nil }
        if jpeg {
            return rep.representation(using: .jpeg, properties: [.compressionFactor: quality])
        }
        return rep.representation(using: .png, properties: [:])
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
