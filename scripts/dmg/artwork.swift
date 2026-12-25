// Generate native Mac artwork without opening Finder or requiring a GUI session.
import AppKit

func drawPNG(_ path: String, width: Int, height: Int, scale: Int, draw: () -> Void) throws {
    let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: width * scale,
        pixelsHigh: height * scale, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true,
        isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    bitmap.size = NSSize(width: width, height: height)
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: bitmap)
    draw()
    NSGraphicsContext.restoreGraphicsState()
    try bitmap.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: path))
}

let green = NSColor(srgbRed: 61/255, green: 214/255, blue: 140/255, alpha: 1)

func drawIcon(points: Int) {
    let scale = CGFloat(points) / 128
    NSGraphicsContext.current!.cgContext.scaleBy(x: scale, y: scale)
    let tile = NSBezierPath(roundedRect: NSRect(x: 12, y: 12, width: 104, height: 104),
                            xRadius: 24, yRadius: 24)
    NSGraphicsContext.saveGraphicsState()
    let shadow = NSShadow()
    shadow.shadowBlurRadius = 3 * scale
    shadow.shadowOffset = NSSize(width: 0, height: -1.5 * scale)
    shadow.shadowColor = .black.withAlphaComponent(0.34)
    shadow.set()
    NSColor.black.setFill()
    tile.fill()
    NSGraphicsContext.restoreGraphicsState()
    NSGradient(starting: NSColor(white: 0.21, alpha: 1), ending: NSColor(white: 0.055, alpha: 1))!
        .draw(in: tile, angle: -90)
    NSColor.white.withAlphaComponent(0.19).setStroke()
    tile.lineWidth = 0.9
    tile.stroke()

    // Mirror the Android launcher vector in AppKit's bottom-up coordinates.
    let context = NSGraphicsContext.current!.cgContext
    context.translateBy(x: 64, y: 64)
    let zoom: CGFloat = points <= 32 ? 1.43 : 1.33
    context.scaleBy(x: zoom, y: -zoom)
    context.translateBy(x: -54, y: -54)
    let mark = NSBezierPath()
    mark.move(to: NSPoint(x: 32, y: 71))
    for x: CGFloat in [32, 54] {
        mark.line(to: NSPoint(x: x, y: 44))
        mark.curve(to: NSPoint(x: x+22, y: 44), controlPoint1: NSPoint(x: x, y: 29.33),
                   controlPoint2: NSPoint(x: x+22, y: 29.33))
        mark.line(to: NSPoint(x: x+22, y: x == 32 ? 57 : 71))
        if x == 32 { mark.move(to: NSPoint(x: 54, y: 57)) }
    }
    mark.lineCapStyle = .round
    mark.lineWidth = 8
    NSColor(white: 0.98, alpha: 1).setStroke()
    mark.stroke()
    green.setFill()
    NSBezierPath(ovalIn: NSRect(x: 49.5, y: 67.5, width: 9, height: 9)).fill()
}

func drawInstaller() {
    let bounds = NSRect(x: 0, y: 0, width: 640, height: 360)
    NSGradient(starting: NSColor(white: 0.99, alpha: 1), ending: NSColor(white: 0.91, alpha: 1))!
        .draw(in: bounds, angle: -90)
    func center(_ text: String, y: CGFloat, size: CGFloat, weight: NSFont.Weight, opacity: CGFloat) {
        let attrs: [NSAttributedString.Key: Any] = [
            .font: NSFont.systemFont(ofSize: size, weight: weight),
            .foregroundColor: NSColor.black.withAlphaComponent(opacity)
        ]
        let label = NSAttributedString(string: text, attributes: attrs)
        label.draw(at: NSPoint(x: (640 - label.size().width) / 2, y: y))
    }
    center("Install Macroid", y: 288, size: 26, weight: .semibold, opacity: 1)
    center("Drag Macroid to Applications, then open it from there.", y: 257,
           size: 16, weight: .regular, opacity: 0.82)
    let arrow = NSBezierPath()
    arrow.move(to: NSPoint(x: 284, y: 157))
    arrow.line(to: NSPoint(x: 356, y: 157))
    arrow.move(to: NSPoint(x: 341, y: 172))
    arrow.line(to: NSPoint(x: 356, y: 157))
    arrow.line(to: NSPoint(x: 341, y: 142))
    arrow.lineWidth = 5
    arrow.lineJoinStyle = .round
    arrow.lineCapStyle = .round
    NSColor(srgbRed: 0.04, green: 0.58, blue: 0.34, alpha: 1).setStroke()
    arrow.stroke()
}

let folder = CommandLine.arguments[1]
for scale in [1, 2] {
    let suffix = scale == 1 ? "" : "@2x"
    try drawPNG("\(folder)/background\(suffix).png", width: 640, height: 360, scale: scale, draw: drawInstaller)
    guard CommandLine.arguments.contains("--icons") else { continue }
    for size in [16, 32, 128, 256, 512] {
        try drawPNG("\(folder)/AppIcon.iconset/icon_\(size)x\(size)\(suffix).png",
                    width: size, height: size, scale: scale) { drawIcon(points: size) }
    }
}
