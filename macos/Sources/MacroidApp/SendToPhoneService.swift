import AppKit
import Foundation

/// Finder Services provider for "Send to Phone".
final class SendToPhoneService: NSObject {
    static let shared = SendToPhoneService()

    @objc func sendSelectedFilesToPhone(
        _ pasteboard: NSPasteboard,
        userData: String?,
        error: AutoreleasingUnsafeMutablePointer<NSString?>
    ) {
        let urls = SendToPhoneSelection.fileURLs(from: pasteboard)
        guard !urls.isEmpty else {
            error.pointee = "Select a file to send to the phone."
            return
        }
        Task { @MainActor in
            await MacroidAppDelegate.model?.start()
            await MacroidAppDelegate.model?.sendSelectedFiles(urls)
            MacroidAppDelegate.requestMainWindow()
        }
    }
}
