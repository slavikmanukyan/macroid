import AppKit
import SwiftUI

struct PermissionGuideView: View {
    let permission: GuidedPermission
    let state: GuideState
    let bundle: URL
    let dismiss: () -> Void
    @Environment(\.accessibilityReduceMotion) private var reduceMotion

    private var dragURL: URL? { permission.dragURL(for: bundle) }

    private var instructions: String {
        if permission == .notifications {
            return "Select Macroid in Notifications and turn on Allow Notifications."
        }
        guard dragURL != nil else {
            return "Open Macroid from Applications, then try again."
        }
        return "Turn on Macroid. If it’s missing, drag this icon to the list or click + to add it."
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            HStack {
                Text("Macroid").font(.subheadline.weight(.semibold)).foregroundStyle(.secondary)
                Spacer()
                Button(action: dismiss) { Image(systemName: "xmark.circle.fill").font(.title3) }
                    .buttonStyle(.plain).foregroundStyle(.secondary).accessibilityLabel("Close guide")
            }
            HStack(spacing: 12) {
                if let dragURL, !state.granted {
                    DraggableAppIcon(url: dragURL)
                        .frame(width: 64, height: 64)
                        .help("Drag Macroid into the permission list")
                }
                VStack(alignment: .leading, spacing: 5) {
                    Label(state.granted ? "Access granted" : permission.title,
                          systemImage: state.granted ? "checkmark.circle.fill" : state.arrow)
                        .font(.headline)
                        .foregroundStyle(MacroidTheme.success)
                        .symbolEffect(.pulse, isActive: !reduceMotion && !state.granted)
                    Text(state.granted ? "Macroid can now use \(permission.title)." : instructions)
                        .font(.callout).fixedSize(horizontal: false, vertical: true)
                }
            }
            if let dragURL, !state.granted {
                Divider()
                HStack {
                    Button("Show in Finder") {
                        dismiss()
                        NSWorkspace.shared.activateFileViewerSelecting([dragURL])
                    }
                    .buttonStyle(.link)
                    Spacer()
                    Button("Done", action: dismiss).buttonStyle(.macroid)
                }
            }
        }
        .padding(16)
        .frame(width: 314)
        .background(MacroidTheme.cardFill, in: RoundedRectangle(cornerRadius: 18))
        .overlay(RoundedRectangle(cornerRadius: 18).strokeBorder(MacroidTheme.cardStroke))
        .animation(reduceMotion ? nil : .easeOut(duration: 0.18), value: state.granted)
    }
}

struct DraggableAppIcon: NSViewRepresentable {
    static func pasteboardItem(for url: URL) -> NSPasteboardItem {
        let item = NSPasteboardItem()
        item.setString(url.absoluteString, forType: .fileURL)
        return item
    }

    let url: URL
    func makeNSView(context: Context) -> Icon {
        let view = Icon()
        view.url = url
        view.image = NSWorkspace.shared.icon(forFile: url.path)
        view.imageScaling = .scaleProportionallyUpOrDown
        view.setAccessibilityLabel("Drag Macroid to System Settings")
        return view
    }
    func updateNSView(_ nsView: Icon, context: Context) {}

    final class Icon: NSImageView, NSDraggingSource {
        var url: URL?
        override func acceptsFirstMouse(for event: NSEvent?) -> Bool { true }
        override func mouseDown(with event: NSEvent) {}
        override func mouseDragged(with event: NSEvent) {
            guard let url, let image else { return }
            let item = NSDraggingItem(pasteboardWriter: DraggableAppIcon.pasteboardItem(for: url))
            item.setDraggingFrame(bounds, contents: image)
            beginDraggingSession(with: [item], event: event, source: self)
        }
        func draggingSession(_ session: NSDraggingSession,
                             sourceOperationMaskFor context: NSDraggingContext) -> NSDragOperation {
            [.copy, .link, .generic]
        }
        override func resetCursorRects() { addCursorRect(bounds, cursor: .openHand) }
    }
}
