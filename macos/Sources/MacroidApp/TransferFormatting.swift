import Foundation

/// Human-readable transfer copy shared by the menu bar, history, and tests.
enum TransferFormatting {
    static func fileSize(_ bytes: Int) -> String {
        ByteCountFormatter.string(fromByteCount: Int64(max(0, bytes)), countStyle: .file)
    }

    static func percent(_ fraction: Double) -> String {
        let clamped = min(max(fraction, 0), 1)
        return "\(Int((clamped * 100).rounded()))%"
    }

    static func progressCaption(transferred: Int, total: Int, fraction: Double) -> String {
        "\(fileSize(transferred)) / \(fileSize(total)) · \(percent(fraction))"
    }

    static func incomingOfferCaption(byteLength: Int, senderName: String) -> String {
        "\(fileSize(byteLength)) from \(senderName)"
    }

    /// Clock time that stays still. File activity must not tick every second.
    static func stableTimestamp(
        _ date: Date,
        now: Date = Date(),
        calendar: Calendar = .current,
        locale: Locale = .current
    ) -> String {
        let formatter = DateFormatter()
        formatter.locale = locale
        formatter.calendar = calendar
        if calendar.isDate(date, inSameDayAs: now) {
            formatter.dateStyle = .none
            formatter.timeStyle = .short
        } else {
            formatter.dateStyle = .medium
            formatter.timeStyle = .short
        }
        return formatter.string(from: date)
    }

    /// SF Symbol for a filename extension. Unknown types fall back to `doc`.
    static func symbolName(forFilename filename: String) -> String {
        let ext = (filename as NSString).pathExtension.lowercased()
        switch ext {
        case "png", "jpg", "jpeg", "gif", "heic", "heif", "webp", "tif", "tiff", "bmp":
            return "photo"
        case "mp4", "mov", "m4v", "avi", "mkv":
            return "film"
        case "mp3", "wav", "aac", "m4a", "flac", "aiff":
            return "waveform"
        case "zip", "gz", "tgz", "tar", "7z", "rar":
            return "archivebox"
        case "pdf":
            return "doc.richtext"
        case "txt", "md", "rtf", "csv", "json":
            return "doc.text"
        default:
            return "doc"
        }
    }
}
