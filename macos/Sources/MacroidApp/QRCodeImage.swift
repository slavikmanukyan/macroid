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
                    .fill(Color.black.opacity(0.06))
                    .frame(width: dimension, height: dimension)
                    .overlay {
                        Text("QR unavailable")
                            .font(.caption)
                            .foregroundStyle(Color.black.opacity(0.6))
                    }
                    .accessibilityLabel("Pairing QR code unavailable")
            }
        }
        .padding(14)
        .background(Color.white)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: 16, style: .continuous)
                .strokeBorder(MacroidTheme.cardStroke, lineWidth: 1)
        }
        .shadow(color: Color.black.opacity(0.08), radius: 10, y: 4)
    }
}
