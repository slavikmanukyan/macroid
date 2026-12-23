import Foundation
import MacroidProtocol

/// One node in the Phone Files tree. `path` is the browse path from the phone root.
struct PhoneFileNode: Identifiable, Equatable, Sendable {
    var path: String
    var name: String
    var directory: Bool
    var byteLength: Int?
    var childrenLoaded: Bool
    var children: [PhoneFileNode]

    var id: String { path }

    var hasItems: Bool? {
        guard directory, childrenLoaded else { return nil }
        return !children.isEmpty
    }

    var folderStatus: String? {
        guard directory else { return nil }
        guard childrenLoaded else { return nil }
        if children.isEmpty { return "Empty" }
        return children.count == 1 ? "1 item" : "\(children.count) items"
    }

    /// OutlineGroup hides the disclosure triangle when children is nil.
    var outlineChildren: [PhoneFileNode]? {
        directory ? children : nil
    }
}

enum PhoneFileTree {
    static func roots(
        listings: [String: [FileListEntry]],
        supportsBrowse: Bool
    ) -> [PhoneFileNode] {
        FileBrowsePath.roots.map { name in
            node(
                path: name,
                entry: FileListEntry(name: name, directory: true),
                listings: listings,
                supportsBrowse: supportsBrowse
            )
        }
    }

    static func node(
        path: String,
        entry: FileListEntry,
        listings: [String: [FileListEntry]],
        supportsBrowse: Bool
    ) -> PhoneFileNode {
        let loaded = supportsBrowse && listings[path] != nil
        let children: [PhoneFileNode]
        if entry.directory, loaded, let entries = listings[path] {
            children = entries.compactMap { child in
                guard let childPath = FileBrowsePath.joining(path, child.name) else { return nil }
                return node(
                    path: childPath,
                    entry: child,
                    listings: listings,
                    supportsBrowse: supportsBrowse
                )
            }
        } else {
            children = []
        }
        return PhoneFileNode(
            path: path,
            name: entry.name,
            directory: entry.directory,
            byteLength: entry.byteLength,
            childrenLoaded: loaded,
            children: children
        )
    }

    static func find(_ path: String, in nodes: [PhoneFileNode]) -> PhoneFileNode? {
        for node in nodes {
            if node.path == path { return node }
            if let match = find(path, in: node.children) { return match }
        }
        return nil
    }
}
