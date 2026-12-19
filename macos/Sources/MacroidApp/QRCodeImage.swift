import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import SwiftUI

/// Renders a `macroid://pair?...` URI as a nearest-neighbor QR bitmap.
enum QRCodeImage {
    static func nsImage(from string: String, dimension: CGFloat = 220) -> NSImage? {
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(string.utf8)
        filter.correctionLevel = "M"
        guard let output = filter.outputImage else { return nil }

        let scale = dimension / output.extent.width
        let scaled = output.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let context = CIContext(options: [.useSoftwareRenderer: false])
        guard let cgImage = context.createCGImage(scaled, from: scaled.extent) else {
            return nil
        }
        let image = NSImage(cgImage: cgImage, size: NSSize(width: dimension, height: dimension))
        image.isTemplate = false
        return image
    }
}

struct QRCodeView: View {
    let payload: String
    var dimension: CGFloat = 220

    var body: some View {
        Group {
            if let image = QRCodeImage.nsImage(from: payload, dimension: dimension) {
                Image(nsImage: image)
                    .interpolation(.none)
                    .resizable()
                    .frame(width: dimension, height: dimension)
                    .accessibilityLabel("Pairing QR code")
                    .accessibilityHint("Scan with the Macroid Android app")
            } else {
                RoundedRectangle(cornerRadius: 8)
                    .fill(.quaternary)
                    .frame(width: dimension, height: dimension)
                    .overlay {
                        Text("QR unavailable")
                            .font(.caption)
                            .foregroundStyle(.secondary)
                    }
                    .accessibilityLabel("Pairing QR code unavailable")
            }
        }
        .padding(8)
        .background(.background)
        .clipShape(RoundedRectangle(cornerRadius: 10, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 10, style: .continuous)
                .strokeBorder(.separator, lineWidth: 1)
        }
    }
}
