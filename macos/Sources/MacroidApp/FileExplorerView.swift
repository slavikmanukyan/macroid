import AppKit
import MacroidProtocol
import SwiftUI
import UniformTypeIdentifiers

struct FileExplorerView: View {
    @Environment(AppModel.self) private var model
    @State private var selectedPath: String?
    @State private var dropTargeted = false
    @State private var pendingDelete: PhoneFileNode?
    @State private var pendingRename: PhoneFileNode?
    @State private var renameDraft = ""

    var body: some View {
        VStack(alignment: .leading, spacing: 12) {
            header
            if !model.peerSupportsFileBrowse && model.phoneBrowseError == nil {
                Text("Update the phone app to browse files. You can still upload with Send File or drag a file here.")
                    .font(.callout)
                    .foregroundStyle(.secondary)
                    .fixedSize(horizontal: false, vertical: true)
            }
            fileTree
            footer
        }
        .padding(16)
        .frame(minWidth: 560, minHeight: 460)
        .background(dropTargeted ? MacroidTheme.accentFill : Color.clear)
        .background(MacroidTheme.background)
        .onDrop(of: [UTType.fileURL], isTargeted: $dropTargeted, perform: handleDrop)
        .task {
            await model.refreshPhoneFiles()
        }
        .alert("Delete from phone?", isPresented: deleteAlertPresented) {
            Button("Delete", role: .destructive) {
                if let pendingDelete {
                    Task { await model.deletePhoneItem(path: pendingDelete.path) }
                }
                pendingDelete = nil
            }
            Button("Cancel", role: .cancel) {
                pendingDelete = nil
            }
        } message: {
            Text(deleteAlertMessage)
        }
        .alert("Rename", isPresented: renameAlertPresented) {
            TextField("Name", text: $renameDraft)
            Button("Rename") {
                if let pendingRename {
                    Task { await model.renamePhoneItem(path: pendingRename.path, newName: renameDraft) }
                }
                pendingRename = nil
            }
            Button("Cancel", role: .cancel) {
                pendingRename = nil
            }
        } message: {
            Text("Enter a new name for this item on the phone.")
        }
    }

    private var header: some View {
        HStack(spacing: 8) {
            Image(systemName: "folder.fill")
                .font(.system(size: 12, weight: .semibold))
                .foregroundStyle(.white)
                .frame(width: 24, height: 24)
                .background(MacroidTheme.accent, in: RoundedRectangle(cornerRadius: 6, style: .continuous))
                .accessibilityHidden(true)
            Text("Phone Files")
                .font(.system(size: 14, weight: .semibold))

            Spacer()

            Button("Refresh") {
                Task { await model.refreshPhoneFiles() }
            }
            .buttonStyle(.macroid)
            .disabled(model.phoneBrowseLoading)

            Button("Upload…") {
                model.chooseAndSendFile()
            }
            .buttonStyle(.macroid)
            .disabled(model.activePeer == nil)

            Button("Download") {
                guard let selectedPath,
                      let node = PhoneFileTree.find(selectedPath, in: model.phoneFileTree),
                      !node.directory else { return }
                Task { await model.downloadPhoneFile(at: node.path) }
            }
            .buttonStyle(.macroidPrimary)
            .disabled(!canDownload)
            .keyboardShortcut(.defaultAction)
        }
    }

    private var fileTree: some View {
        List(selection: $selectedPath) {
            ForEach(model.phoneFileTree) { node in
                PhoneFileTreeRow(
                    node: node,
                    selectedPath: $selectedPath,
                    pendingDelete: $pendingDelete,
                    pendingRename: $pendingRename,
                    renameDraft: $renameDraft
                )
            }
        }
        .scrollContentBackground(.hidden)
        .background(MacroidTheme.cardFill)
        .clipShape(RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous))
        .overlay {
            RoundedRectangle(cornerRadius: MacroidTheme.cardRadius, style: .continuous)
                .strokeBorder(MacroidTheme.cardStroke)
        }
        .overlay {
            if model.phoneBrowseLoading && model.phoneFileTree.allSatisfy({ !$0.childrenLoaded }) {
                ProgressView()
            }
        }
        .overlay(alignment: .bottom) {
            if dropTargeted {
                Text("Drop files to send to the phone")
                    .font(.caption)
                    .padding(8)
                    .background(.regularMaterial, in: Capsule())
                    .padding(.bottom, 8)
            }
        }
    }

    private var footer: some View {
        VStack(alignment: .leading, spacing: 4) {
            if let error = model.phoneBrowseError {
                Text(error)
                    .font(.caption)
                    .foregroundStyle(.red)
            } else if let message = model.lastActionMessage {
                Text(message)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
            Text("Double-click a folder to open it. Double-click a file to download and open it. Drag files here to upload, or drag a phone file out to download it.")
                .font(.caption2)
                .foregroundStyle(.secondary)
                .fixedSize(horizontal: false, vertical: true)
            if let latest = model.fileHistory.first {
                Text(latest.summary)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
    }

    private var canDownload: Bool {
        guard model.peerSupportsFileBrowse, let selectedPath else { return false }
        return PhoneFileTree.find(selectedPath, in: model.phoneFileTree)?.directory == false
    }

    private var deleteAlertPresented: Binding<Bool> {
        Binding(
            get: { pendingDelete != nil },
            set: { if !$0 { pendingDelete = nil } }
        )
    }

    private var renameAlertPresented: Binding<Bool> {
        Binding(
            get: { pendingRename != nil },
            set: { if !$0 { pendingRename = nil } }
        )
    }

    private var deleteAlertMessage: String {
        guard let pendingDelete else { return "This cannot be undone." }
        if pendingDelete.directory {
            return "Delete the folder \(pendingDelete.name) and everything inside it from the phone? This cannot be undone."
        }
        return "Delete \(pendingDelete.name) from the phone? This cannot be undone."
    }

    private func handleDrop(providers: [NSItemProvider]) -> Bool {
        Task { @MainActor in
            var urls: [URL] = []
            for provider in providers {
                if let url = await loadFileURL(from: provider) {
                    urls.append(url)
                }
            }
            await model.sendSelectedFiles(urls)
        }
        return true
    }

    private func loadFileURL(from provider: NSItemProvider) async -> URL? {
        await withCheckedContinuation { continuation in
            provider.loadItem(forTypeIdentifier: UTType.fileURL.identifier, options: nil) { item, _ in
                if let url = item as? URL {
                    continuation.resume(returning: url)
                } else if let data = item as? Data,
                          let url = URL(dataRepresentation: data, relativeTo: nil) {
                    continuation.resume(returning: url)
                } else if let string = item as? String {
                    continuation.resume(returning: URL(string: string) ?? URL(fileURLWithPath: string))
                } else {
                    continuation.resume(returning: nil)
                }
            }
        }
    }
}

private struct PhoneFileTreeRow: View {
    @Environment(AppModel.self) private var model
    let node: PhoneFileNode
    @Binding var selectedPath: String?
    @Binding var pendingDelete: PhoneFileNode?
    @Binding var pendingRename: PhoneFileNode?
    @Binding var renameDraft: String
    @State private var expanded = false

    var body: some View {
        if node.directory {
            DisclosureGroup(isExpanded: $expanded) {
                if !model.peerSupportsFileBrowse {
                    Text("Update the phone app to see files in this folder.")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else if !node.childrenLoaded {
                    Text("Loading…")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else if node.children.isEmpty {
                    Text("Empty")
                        .font(.caption)
                        .foregroundStyle(.secondary)
                } else {
                    ForEach(node.children) { child in
                        PhoneFileTreeRow(
                            node: child,
                            selectedPath: $selectedPath,
                            pendingDelete: $pendingDelete,
                            pendingRename: $pendingRename,
                            renameDraft: $renameDraft
                        )
                    }
                }
            } label: {
                rowLabel
            }
            .onChange(of: expanded) { _, isExpanded in
                if isExpanded {
                    Task { await model.expandPhoneFolder(node.path) }
                }
            }
        } else {
            rowLabel
                .tag(node.path)
        }
    }

    private var rowLabel: some View {
        HStack {
            Image(systemName: node.directory ? (node.hasItems == true ? "folder.fill" : "folder") : "doc")
                .foregroundStyle(.secondary)
                .frame(width: 16)
            Text(node.name)
            Spacer()
            if let status = node.folderStatus {
                Text(status)
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else if node.directory && model.peerSupportsFileBrowse && !node.childrenLoaded {
                Text("…")
                    .font(.caption)
                    .foregroundStyle(.secondary)
            } else if let bytes = node.byteLength, !node.directory {
                Text(TransferFormatting.fileSize(bytes))
                    .font(.caption)
                    .foregroundStyle(.secondary)
            }
        }
        .contentShape(Rectangle())
        .tag(node.path)
        .onTapGesture(count: 2) {
            openNode()
        }
        .onTapGesture {
            selectedPath = node.path
        }
        .contextMenu {
            Button("Open") {
                openNode()
            }
            if !node.directory {
                Button("Download") {
                    Task { await model.downloadPhoneFile(at: node.path) }
                }
                .disabled(!model.peerSupportsFileBrowse)
            }
            Button("Rename") {
                pendingRename = node
                renameDraft = node.name
            }
            .disabled(!canManage)
            Button("Delete", role: .destructive) {
                pendingDelete = node
            }
            .disabled(!canManage)
            Divider()
            Button("Copy Path") {
                NSPasteboard.general.clearContents()
                NSPasteboard.general.setString(node.path, forType: .string)
            }
            Button("Refresh") {
                Task { await model.refreshPhoneFiles() }
            }
        }
        .onDrag {
            dragProvider(for: node)
        }
    }

    private var canManage: Bool {
        model.peerSupportsFileManage && node.path.contains("/")
    }

    private func openNode() {
        selectedPath = node.path
        if node.directory {
            expanded = true
            Task { await model.expandPhoneFolder(node.path) }
        } else {
            Task { await model.openPhoneItem(node) }
        }
    }

    private func dragProvider(for node: PhoneFileNode) -> NSItemProvider {
        guard !node.directory, model.peerSupportsFileBrowse else {
            return NSItemProvider()
        }
        let path = node.path
        let name = node.name
        let provider = NSItemProvider()
        provider.suggestedName = name
        provider.registerFileRepresentation(
            forTypeIdentifier: UTType.data.identifier,
            fileOptions: [],
            visibility: .all
        ) { completion in
            Task { @MainActor in
                if let url = await model.pullPhoneFileForDrag(path: path) {
                    completion(url, false, nil)
                } else {
                    completion(nil, false, CocoaError(.fileNoSuchFile))
                }
            }
            return nil
        }
        return provider
    }
}
