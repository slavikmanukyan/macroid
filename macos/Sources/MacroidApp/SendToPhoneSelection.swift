import AppKit
import Foundation

/// Reads Finder / Services file selections for the existing file-drop send path.
enum SendToPhoneSelection {
    static func fileURLs(from pasteboard: NSPasteboard) -> [URL] {
        var urls: [URL] = []
        if let objects = pasteboard.readObjects(
            forClasses: [NSURL.self],
            options: [.urlReadingFileURLsOnly: true]
        ) as? [URL] {
            urls.append(contentsOf: objects)
        }
        if urls.isEmpty, let paths = pasteboard.propertyList(
            forType: NSPasteboard.PasteboardType("NSFilenamesPboardType")
        ) as? [String] {
            urls.append(contentsOf: paths.map { URL(fileURLWithPath: $0) })
        }
        return uniqueExistingFiles(urls)
    }

    static func uniqueExistingFiles(_ urls: [URL]) -> [URL] {
        var seen = Set<String>()
        var files: [URL] = []
        for url in urls {
            let standardized = url.standardizedFileURL
            var isDirectory: ObjCBool = false
            guard FileManager.default.fileExists(atPath: standardized.path, isDirectory: &isDirectory),
                  !isDirectory.boolValue
            else {
                continue
            }
            if seen.insert(standardized.path).inserted {
                files.append(standardized)
            }
        }
        return files
    }
}
