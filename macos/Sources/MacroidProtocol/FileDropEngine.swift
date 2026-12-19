import Foundation

public protocol FileDropStorage: Sendable {
    var downloadsDirectory: URL { get }
    var temporaryDirectory: URL { get }
}

public struct DirectoryFileDropStorage: FileDropStorage {
    public var downloadsDirectory: URL
    public var temporaryDirectory: URL

    public init(downloadsDirectory: URL, temporaryDirectory: URL) {
        self.downloadsDirectory = downloadsDirectory
        self.temporaryDirectory = temporaryDirectory
    }

    public static func systemDefault() -> DirectoryFileDropStorage {
        let downloads = FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first
            ?? FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Downloads")
        let temp = FileManager.default.temporaryDirectory.appendingPathComponent("MacroidFileDrop", isDirectory: true)
        return DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
    }
}

/// Chunked sender/receiver for `file.drop.*`. Confirmation is required before inbound writes.
public final class FileDropEngine: @unchecked Sendable {
    private let storage: FileDropStorage
    private let fileManager: FileManager
    private let lock = NSLock()

    private var pendingOffer: PendingFileDrop?
    private var inbound: InboundTransfer?
    private var completing: CompletingInbound?
    private var outbound: OutboundTransfer?
    public private(set) var lastSavedURL: URL?

    /// Test seam invoked after inbound completion is armed and before SHA-256 verification.
    var inboundCompletionVerificationGate: (@Sendable () async -> Void)?

    public init(storage: FileDropStorage = DirectoryFileDropStorage.systemDefault(), fileManager: FileManager = .default) {
        self.storage = storage
        self.fileManager = fileManager
        cleanupStaleTemps()
    }

    public var pendingIncoming: PendingFileDrop? {
        lock.lock(); defer { lock.unlock() }
        return pendingOffer
    }

    public var inboundProgress: FileDropProgress? {
        lock.lock(); defer { lock.unlock() }
        if let completing, !completing.aborted {
            return FileDropProgress(
                transferId: completing.transfer.offer.transferId.description,
                filename: completing.transfer.sanitizedFilename,
                bytesTransferred: completing.transfer.bytesReceived,
                byteLength: completing.transfer.offer.byteLength,
                direction: .inbound
            )
        }
        guard let inbound else { return nil }
        return FileDropProgress(
            transferId: inbound.offer.transferId.description,
            filename: inbound.sanitizedFilename,
            bytesTransferred: inbound.bytesReceived,
            byteLength: inbound.offer.byteLength,
            direction: .inbound
        )
    }

    public var outboundProgress: FileDropProgress? {
        lock.lock(); defer { lock.unlock() }
        guard let outbound else { return nil }
        return FileDropProgress(
            transferId: outbound.offer.transferId.description,
            filename: outbound.offer.filename,
            bytesTransferred: outbound.offset,
            byteLength: outbound.offer.byteLength,
            direction: .outbound
        )
    }

    public var outboundOffer: FileDropOffer? {
        lock.lock(); defer { lock.unlock() }
        return outbound?.offer
    }

    // MARK: - Sender

    public func beginSend(fileURL: URL, mimeType: String? = nil, transferId: LowercaseUUID = LowercaseUUID()) throws -> FileDropOffer {
        lock.lock(); defer { lock.unlock() }
        if outbound != nil { throw FileDropError.busy }
        guard let filename = FileNameSanitizer.sanitize(fileURL.lastPathComponent) else {
            throw FileDropError.invalidFilename
        }
        let digest = try FileDropDigest.sha256(ofFile: fileURL)
        guard digest.byteLength <= MacroidConstants.maxFileDropBytes else {
            throw FileDropError.tooLarge
        }
        let offer = FileDropOffer(
            transferId: transferId,
            filename: filename,
            byteLength: digest.byteLength,
            sha256: digest.hash,
            mimeType: mimeType,
            chunkSize: MacroidConstants.fileDropChunkBytes
        )
        outbound = OutboundTransfer(offer: offer, fileURL: fileURL, offset: 0, accepted: false)
        return offer
    }

    public func handleAccept(_ accept: FileDropAccept) throws {
        lock.lock(); defer { lock.unlock() }
        guard var current = outbound, current.offer.transferId == accept.transferId else {
            throw FileDropError.unknownTransfer
        }
        if !accept.accepted {
            outbound = nil
            throw FileDropError.cancelled
        }
        guard accept.resumeOffset >= 0, accept.resumeOffset <= current.offer.byteLength else {
            throw FileDropError.unexpectedOffset
        }
        current.accepted = true
        current.offset = accept.resumeOffset
        outbound = current
    }

    public func nextChunk() throws -> FileDropChunk? {
        lock.lock(); defer { lock.unlock() }
        guard var current = outbound, current.accepted else {
            throw FileDropError.notAccepted
        }
        if current.offset >= current.offer.byteLength {
            return nil
        }
        let handle = try FileHandle(forReadingFrom: current.fileURL)
        defer { try? handle.close() }
        try handle.seek(toOffset: UInt64(current.offset))
        let remaining = current.offer.byteLength - current.offset
        let want = min(current.offer.chunkSize, remaining)
        let data = try handle.read(upToCount: want) ?? Data()
        guard !data.isEmpty else {
            throw FileDropError.ioFailure
        }
        let index = current.offer.chunkSize == 0 ? 0 : current.offset / current.offer.chunkSize
        let chunk = FileDropChunk.make(
            transferId: current.offer.transferId,
            index: index,
            offset: current.offset,
            bytes: data
        )
        current.offset += data.count
        outbound = current
        return chunk
    }

    public func completeMessage() throws -> FileDropComplete {
        lock.lock(); defer { lock.unlock() }
        guard let current = outbound, current.accepted else {
            throw FileDropError.notAccepted
        }
        guard current.offset == current.offer.byteLength else {
            throw FileDropError.unexpectedOffset
        }
        let complete = FileDropComplete(
            transferId: current.offer.transferId,
            sha256: current.offer.sha256,
            byteLength: current.offer.byteLength
        )
        outbound = nil
        return complete
    }

    public func cancelOutbound(reason: String = "user_cancelled") -> FileDropCancel? {
        lock.lock(); defer { lock.unlock() }
        guard let current = outbound else { return nil }
        outbound = nil
        return FileDropCancel(transferId: current.offer.transferId, reason: reason)
    }

    // MARK: - Receiver

    @discardableResult
    public func handleOffer(_ offer: FileDropOffer, senderName: String) throws -> PendingFileDrop {
        lock.lock(); defer { lock.unlock() }
        guard offer.chunkSize >= 1, offer.chunkSize <= MacroidConstants.maxFileDropChunkBytes else {
            throw FileDropError.invalidChunk
        }
        guard offer.byteLength >= 0, offer.byteLength <= MacroidConstants.maxFileDropBytes else {
            throw FileDropError.tooLarge
        }
        guard let sanitized = FileNameSanitizer.sanitize(offer.filename) else {
            throw FileDropError.invalidFilename
        }
        let matchingInbound = inbound.map { matchesResume($0.offer, offer) } ?? false
        let matchingPending = pendingOffer.map { matchesResume($0.offer, offer) } ?? false
        if completing != nil {
            throw FileDropError.busy
        }
        if (pendingOffer != nil || inbound != nil) && !matchingInbound && !matchingPending {
            throw FileDropError.busy
        }
        if matchingInbound {
            inbound = nil
        }
        let pending = PendingFileDrop(offer: offer, senderName: senderName, sanitizedFilename: sanitized)
        pendingOffer = pending
        return pending
    }

    public func decline(reason: String = "user_declined") throws -> FileDropAccept {
        lock.lock(); defer { lock.unlock() }
        guard let pending = pendingOffer else { throw FileDropError.unknownTransfer }
        pendingOffer = nil
        return FileDropAccept(
            transferId: pending.offer.transferId,
            accepted: false,
            resumeOffset: 0,
            reason: reason
        )
    }

    public func acceptPending() throws -> FileDropAccept {
        lock.lock(); defer { lock.unlock() }
        guard let pending = pendingOffer else { throw FileDropError.unknownTransfer }
        pendingOffer = nil
        // Reject planted links before stale-temp cleanup can unlink them and
        // before any write that would follow the link.
        try rejectSymlinkTemp(for: pending.offer.transferId)
        try prepareDirectories()
        let partURL = try partFileURL(for: pending.offer.transferId)
        let metaURL = try metaFileURL(for: pending.offer.transferId)
        try assertSafeFile(partURL, in: storage.temporaryDirectory)
        try assertSafeFile(metaURL, in: storage.temporaryDirectory)
        var resume = 0
        if fileManager.fileExists(atPath: partURL.path),
           let meta = loadMeta(metaURL),
           meta.sha256 == pending.offer.sha256,
           meta.byteLength == pending.offer.byteLength {
            let size = (try? fileManager.attributesOfItem(atPath: partURL.path)[.size] as? NSNumber)?.intValue ?? 0
            if size >= 0 && size <= pending.offer.byteLength {
                resume = size
            } else {
                try? fileManager.removeItem(at: partURL)
            }
        } else {
            try? fileManager.removeItem(at: partURL)
        }
        try assertSafeFile(partURL, in: storage.temporaryDirectory)
        try assertSafeFile(metaURL, in: storage.temporaryDirectory)
        if !fileManager.fileExists(atPath: partURL.path) {
            try Data().write(to: partURL, options: .withoutOverwriting)
        }
        try saveMeta(
            TransferMeta(
                transferId: pending.offer.transferId.description,
                filename: pending.sanitizedFilename,
                sha256: pending.offer.sha256,
                byteLength: pending.offer.byteLength
            ),
            to: metaURL
        )
        inbound = InboundTransfer(
            offer: pending.offer,
            sanitizedFilename: pending.sanitizedFilename,
            partURL: partURL,
            metaURL: metaURL,
            bytesReceived: resume
        )
        return FileDropAccept(
            transferId: pending.offer.transferId,
            accepted: true,
            resumeOffset: resume
        )
    }

    public func handleChunk(_ chunk: FileDropChunk) throws {
        lock.lock(); defer { lock.unlock() }
        guard var current = inbound, current.offer.transferId == chunk.transferId else {
            throw FileDropError.unknownTransfer
        }
        try assertSafeFile(current.partURL, in: storage.temporaryDirectory)
        let bytes = try chunk.decodedBytes()
        guard bytes.count <= MacroidConstants.maxFileDropChunkBytes,
              bytes.count <= current.offer.chunkSize else {
            throw FileDropError.invalidChunk
        }
        guard chunk.offset == current.bytesReceived else {
            throw FileDropError.unexpectedOffset
        }
        guard current.bytesReceived + bytes.count <= current.offer.byteLength else {
            throw FileDropError.tooLarge
        }
        if !fileManager.fileExists(atPath: current.partURL.path) {
            try Data().write(to: current.partURL, options: .withoutOverwriting)
        }
        try rejectSymlink(current.partURL)
        let handle = try FileHandle(forWritingTo: current.partURL)
        defer { try? handle.close() }
        try handle.seek(toOffset: UInt64(current.bytesReceived))
        try handle.write(contentsOf: bytes)
        current.bytesReceived += bytes.count
        inbound = current
    }

    @discardableResult
    public func handleComplete(_ complete: FileDropComplete) throws -> URL {
        let work = try armInboundCompletion(complete)
        do {
            try verifyInboundCompletion(work)
            return try publishInboundCompletion(work)
        } catch {
            discardInboundCompletion(work)
            throw error
        }
    }

    /// Arms completion, then hashes, verifies, and moves the file off the caller.
    /// Disk I/O and SHA-256 run in a detached task so `@MainActor` stays responsive.
    @discardableResult
    public func completeInbound(_ complete: FileDropComplete) async throws -> URL {
        let work = try armInboundCompletion(complete)
        if let inboundCompletionVerificationGate {
            await inboundCompletionVerificationGate()
        }
        do {
            try throwIfCompletionAborted(work)
            return try await Task.detached(priority: .userInitiated) {
                try self.verifyInboundCompletion(work)
                return try self.publishInboundCompletion(work)
            }.value
        } catch {
            let mapped = mappedCompletionError(error, work: work)
            discardInboundCompletion(work)
            throw mapped
        }
    }

    /// Snapshot the inbound transfer and mark it completing. Cheap checks stay on the caller.
    func armInboundCompletion(_ complete: FileDropComplete) throws -> InboundCompletionWork {
        lock.lock(); defer { lock.unlock() }
        guard completing == nil,
              let current = inbound,
              current.offer.transferId == complete.transferId else {
            throw FileDropError.unknownTransfer
        }
        inbound = nil
        completing = CompletingInbound(transfer: current, complete: complete, aborted: false)
        do {
            guard complete.byteLength == current.offer.byteLength,
                  complete.sha256 == current.offer.sha256,
                  current.bytesReceived == current.offer.byteLength else {
                throw FileDropError.hashMismatch
            }
            try assertSafeFile(current.partURL, in: storage.temporaryDirectory)
            try assertSafeFile(current.metaURL, in: storage.temporaryDirectory)
            return InboundCompletionWork(
                transferId: current.offer.transferId,
                partURL: current.partURL,
                metaURL: current.metaURL,
                sanitizedFilename: current.sanitizedFilename,
                expectedSHA256: current.offer.sha256,
                expectedByteLength: current.offer.byteLength
            )
        } catch {
            cleanup(part: current.partURL, meta: current.metaURL)
            completing = nil
            throw error
        }
    }

    /// Full-file SHA-256 of the temp file. Safe to call off the engine lock and off `@MainActor`.
    func verifyInboundCompletion(_ work: InboundCompletionWork) throws {
        try throwIfCompletionAborted(work)
        try assertSafeFile(work.partURL, in: storage.temporaryDirectory)
        let digest = try FileDropDigest.sha256(ofFile: work.partURL)
        guard digest.byteLength == work.expectedByteLength, digest.hash == work.expectedSHA256 else {
            throw FileDropError.hashMismatch
        }
        try throwIfCompletionAborted(work)
    }

    /// Recheck abort/cancel, then move the verified temp file into Downloads.
    func publishInboundCompletion(_ work: InboundCompletionWork) throws -> URL {
        lock.lock(); defer { lock.unlock() }
        guard let current = completing, current.transfer.offer.transferId == work.transferId else {
            throw FileDropError.cancelled
        }
        if current.aborted {
            cleanup(part: current.transfer.partURL, meta: current.transfer.metaURL)
            completing = nil
            throw FileDropError.cancelled
        }
        do {
            try prepareDirectories()
            try assertSafeFile(current.transfer.partURL, in: storage.temporaryDirectory)
            let existing = Set((try? fileManager.contentsOfDirectory(atPath: storage.downloadsDirectory.path)) ?? [])
            let finalName = FileNameSanitizer.collisionSafeName(current.transfer.sanitizedFilename, existing: existing)
            let destination = storage.downloadsDirectory.appendingPathComponent(finalName)
            try assertContained(destination, in: storage.downloadsDirectory)
            try rejectSymlink(destination)
            if fileManager.fileExists(atPath: destination.path) {
                throw FileDropError.ioFailure
            }
            try fileManager.moveItem(at: current.transfer.partURL, to: destination)
            try? fileManager.removeItem(at: current.transfer.metaURL)
            lastSavedURL = destination
            completing = nil
            return destination
        } catch {
            cleanup(part: current.transfer.partURL, meta: current.transfer.metaURL)
            completing = nil
            throw error
        }
    }

    func discardInboundCompletion(_ work: InboundCompletionWork) {
        lock.lock(); defer { lock.unlock() }
        guard let current = completing, current.transfer.offer.transferId == work.transferId else {
            return
        }
        cleanup(part: current.transfer.partURL, meta: current.transfer.metaURL)
        completing = nil
    }

    public func handleCancel(_ cancel: FileDropCancel) {
        lock.lock(); defer { lock.unlock() }
        if pendingOffer?.offer.transferId == cancel.transferId {
            pendingOffer = nil
        }
        if let current = inbound, current.offer.transferId == cancel.transferId {
            cleanup(part: current.partURL, meta: current.metaURL)
            inbound = nil
        }
        if var current = completing, current.transfer.offer.transferId == cancel.transferId {
            current.aborted = true
            completing = current
        }
        if outbound?.offer.transferId == cancel.transferId {
            outbound = nil
        }
    }

    public func cancelInbound(reason: String = "user_cancelled") -> FileDropCancel? {
        lock.lock(); defer { lock.unlock() }
        if let pending = pendingOffer {
            pendingOffer = nil
            return FileDropCancel(transferId: pending.offer.transferId, reason: reason)
        }
        if let current = inbound {
            cleanup(part: current.partURL, meta: current.metaURL)
            inbound = nil
            return FileDropCancel(transferId: current.offer.transferId, reason: reason)
        }
        guard var current = completing else { return nil }
        current.aborted = true
        completing = current
        return FileDropCancel(transferId: current.transfer.offer.transferId, reason: reason)
    }

    public func pauseInboundOnDisconnect() {
        lock.lock(); defer { lock.unlock() }
        inbound = nil
        pendingOffer = nil
        if var current = completing {
            current.aborted = true
            completing = current
        }
    }

    public func resumeOfferIfNeeded() -> FileDropOffer? {
        lock.lock(); defer { lock.unlock() }
        return outbound?.offer
    }

    // MARK: - Internals

    private func prepareDirectories() throws {
        try fileManager.createDirectory(at: storage.temporaryDirectory, withIntermediateDirectories: true)
        try fileManager.createDirectory(at: storage.downloadsDirectory, withIntermediateDirectories: true)
        cleanupStaleTemps()
    }

    /// Drops abandoned `.part` / `.json` files so a cancelled transfer cannot fill the disk.
    func cleanupStaleTemps(maxAge: TimeInterval = MacroidConstants.staleFileDropTempAgeSeconds) {
        guard let items = try? fileManager.contentsOfDirectory(
            at: storage.temporaryDirectory,
            includingPropertiesForKeys: [.contentModificationDateKey, .isSymbolicLinkKey],
            options: [.skipsHiddenFiles]
        ) else {
            return
        }
        let cutoff = Date().addingTimeInterval(-maxAge)
        for url in items {
            let name = url.lastPathComponent
            guard name.hasSuffix(".part") || name.hasSuffix(".json") else { continue }
            if (try? rejectSymlink(url)) == nil {
                try? fileManager.removeItem(at: url)
                continue
            }
            let modified = (try? url.resourceValues(forKeys: [.contentModificationDateKey]))?.contentModificationDate
            if let modified, modified < cutoff {
                try? fileManager.removeItem(at: url)
            }
        }
    }

    private func rejectSymlinkTemp(for transferId: LowercaseUUID) throws {
        let part = storage.temporaryDirectory.appendingPathComponent("\(transferId.description).part")
        let meta = storage.temporaryDirectory.appendingPathComponent("\(transferId.description).json")
        try rejectSymlink(part)
        try rejectSymlink(meta)
    }

    private func partFileURL(for transferId: LowercaseUUID) throws -> URL {
        let url = storage.temporaryDirectory.appendingPathComponent("\(transferId.description).part")
        try assertSafeFile(url, in: storage.temporaryDirectory)
        return url
    }

    private func metaFileURL(for transferId: LowercaseUUID) throws -> URL {
        let url = storage.temporaryDirectory.appendingPathComponent("\(transferId.description).json")
        try assertSafeFile(url, in: storage.temporaryDirectory)
        return url
    }

    private func matchesResume(_ current: FileDropOffer, _ offer: FileDropOffer) -> Bool {
        current.transferId == offer.transferId &&
            current.sha256 == offer.sha256 &&
            current.byteLength == offer.byteLength
    }

    private func assertContained(_ url: URL, in directory: URL) throws {
        let root = directory.resolvingSymlinksInPath().standardizedFileURL
        let resolved = url.resolvingSymlinksInPath().standardizedFileURL
        let rootPath = root.path.hasSuffix("/") ? root.path : root.path + "/"
        guard resolved.path.hasPrefix(rootPath) else {
            throw FileDropError.ioFailure
        }
    }

    private func rejectSymlink(_ url: URL) throws {
        let values = try? url.resourceValues(forKeys: [.isSymbolicLinkKey])
        if values?.isSymbolicLink == true {
            throw FileDropError.ioFailure
        }
        if (try? fileManager.destinationOfSymbolicLink(atPath: url.path)) != nil {
            throw FileDropError.ioFailure
        }
    }

    private func assertSafeFile(_ url: URL, in directory: URL) throws {
        try rejectSymlink(url)
        try assertContained(url, in: directory)
    }

    private func cleanup(part: URL, meta: URL) {
        try? fileManager.removeItem(at: part)
        try? fileManager.removeItem(at: meta)
    }

    private func saveMeta(_ meta: TransferMeta, to url: URL) throws {
        try assertSafeFile(url, in: storage.temporaryDirectory)
        let data = try JSONEncoder().encode(meta)
        try data.write(to: url, options: .atomic)
    }

    private func loadMeta(_ url: URL) -> TransferMeta? {
        guard (try? assertSafeFile(url, in: storage.temporaryDirectory)) != nil else { return nil }
        guard let data = try? Data(contentsOf: url) else { return nil }
        return try? JSONDecoder().decode(TransferMeta.self, from: data)
    }

    private func throwIfCompletionAborted(_ work: InboundCompletionWork) throws {
        lock.lock(); defer { lock.unlock() }
        guard let current = completing, current.transfer.offer.transferId == work.transferId else {
            throw FileDropError.cancelled
        }
        if current.aborted {
            throw FileDropError.cancelled
        }
    }

    private func mappedCompletionError(_ error: Error, work: InboundCompletionWork) -> Error {
        lock.lock(); defer { lock.unlock() }
        if let current = completing,
           current.transfer.offer.transferId == work.transferId,
           current.aborted {
            return FileDropError.cancelled
        }
        return error
    }
}

private struct OutboundTransfer {
    var offer: FileDropOffer
    var fileURL: URL
    var offset: Int
    var accepted: Bool
}

private struct InboundTransfer {
    var offer: FileDropOffer
    var sanitizedFilename: String
    var partURL: URL
    var metaURL: URL
    var bytesReceived: Int
}

private struct CompletingInbound {
    var transfer: InboundTransfer
    var complete: FileDropComplete
    var aborted: Bool
}

struct InboundCompletionWork: Sendable {
    var transferId: LowercaseUUID
    var partURL: URL
    var metaURL: URL
    var sanitizedFilename: String
    var expectedSHA256: String
    var expectedByteLength: Int
}

private struct TransferMeta: Codable {
    var transferId: String
    var filename: String
    var sha256: String
    var byteLength: Int
}
