import XCTest
@testable import MacroidProtocol

final class FileDropEngineTests: XCTestCase {
    private var root: URL!
    private var downloads: URL!
    private var temp: URL!
    private var sender: FileDropEngine!
    private var receiver: FileDropEngine!

    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent("macroid-filedrop-\(UUID().uuidString)", isDirectory: true)
        downloads = root.appendingPathComponent("Downloads", isDirectory: true)
        temp = root.appendingPathComponent("tmp", isDirectory: true)
        try FileManager.default.createDirectory(at: downloads, withIntermediateDirectories: true)
        try FileManager.default.createDirectory(at: temp, withIntermediateDirectories: true)
        let storage = DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
        sender = FileDropEngine(storage: storage)
        receiver = FileDropEngine(storage: storage)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: root)
    }

    func testSanitizeRejectsTraversalAndControlCharacters() {
        XCTAssertEqual(FileNameSanitizer.sanitize("hello.txt"), "hello.txt")
        XCTAssertEqual(FileNameSanitizer.sanitize("folder/hello.txt"), "hello.txt")
        XCTAssertNil(FileNameSanitizer.sanitize("../secret.txt"))
        XCTAssertNil(FileNameSanitizer.sanitize("..\\secret.txt"))
        XCTAssertNil(FileNameSanitizer.sanitize("foo/../../etc/passwd"))
        XCTAssertNil(FileNameSanitizer.sanitize("hello\u{0007}.txt"))
        XCTAssertNil(FileNameSanitizer.sanitize("hello\u{0000}.txt"))
        XCTAssertNil(FileNameSanitizer.sanitize("CON"))
        XCTAssertNil(FileNameSanitizer.sanitize("nul.txt"))
        XCTAssertNil(FileNameSanitizer.sanitize("COM1.log"))
        XCTAssertNil(FileNameSanitizer.sanitize("LPT9"))
        XCTAssertNil(FileNameSanitizer.sanitize("."))
        XCTAssertNil(FileNameSanitizer.sanitize(".."))
        XCTAssertNil(FileNameSanitizer.sanitize(""))
        XCTAssertEqual(FileNameSanitizer.sanitize(".bashrc"), "bashrc")
        XCTAssertEqual(FileNameSanitizer.sanitize(".DS_Store"), "DS_Store")
        XCTAssertNil(FileNameSanitizer.sanitize("..."))
        XCTAssertEqual(FileNameSanitizer.sanitize(String(repeating: "a", count: 255)), String(repeating: "a", count: 255))
        XCTAssertNil(FileNameSanitizer.sanitize(String(repeating: "a", count: 256)))
        XCTAssertNil(FileNameSanitizer.sanitize(String(repeating: "é", count: 128)))
        XCTAssertEqual(FileNameSanitizer.sanitize(String(repeating: "é", count: 127)), String(repeating: "é", count: 127))
        let longExisting = String(repeating: "b", count: 255)
        let collided = FileNameSanitizer.collisionSafeName(longExisting, existing: [longExisting])
        XCTAssertLessThanOrEqual(FileNameSanitizer.utf8ByteCount(collided), 255)
        XCTAssertNotEqual(collided, longExisting)
    }

    func testCollisionSafeName() {
        XCTAssertEqual(FileNameSanitizer.collisionSafeName("hello.txt", existing: []), "hello.txt")
        XCTAssertEqual(
            FileNameSanitizer.collisionSafeName("hello.txt", existing: ["hello.txt"]),
            "hello (1).txt"
        )
    }

    func testOfferAcceptChunkedTransferAndChecksum() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source, mimeType: "text/plain")
        XCTAssertEqual(offer.filename, "hello.txt")
        XCTAssertEqual(offer.byteLength, 5)
        XCTAssertEqual(offer.sha256, "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824")

        let pending = try receiver.handleOffer(offer, senderName: "My Phone")
        XCTAssertEqual(pending.sanitizedFilename, "hello.txt")
        XCTAssertEqual(pending.senderName, "My Phone")

        let accept = try receiver.acceptPending()
        XCTAssertTrue(accept.accepted)
        XCTAssertEqual(accept.resumeOffset, 0)
        try sender.handleAccept(accept)

        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let complete = try sender.completeMessage()
        let saved = try receiver.handleComplete(complete)
        XCTAssertEqual(saved.lastPathComponent, "hello.txt")
        XCTAssertEqual(try Data(contentsOf: saved), Data("hello".utf8))
    }

    func testDeclineDoesNotWriteFile() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        let decline = try receiver.decline()
        XCTAssertFalse(decline.accepted)
        XCTAssertEqual(decline.reason, "user_declined")
        XCTAssertThrowsError(try sender.handleAccept(decline))
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
    }

    func testMismatchedCompleteTransferIdKeepsInbound() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let mismatched = FileDropComplete(
            transferId: LowercaseUUID(string: "22222222-2222-4222-8222-222222222202")!,
            sha256: offer.sha256,
            byteLength: offer.byteLength
        )
        XCTAssertThrowsError(try receiver.handleComplete(mismatched)) { error in
            XCTAssertEqual(error as? FileDropError, .unknownTransfer)
        }
        XCTAssertEqual(receiver.inboundProgress?.bytesTransferred, offer.byteLength)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.contains { $0.hasSuffix(".part") })
        let saved = try receiver.handleComplete(try sender.completeMessage())
        XCTAssertEqual(try Data(contentsOf: saved), Data("hello".utf8))
    }

    func testReconnectResumeReusesSameReceiverInstance() throws {
        var payload = Data(count: MacroidConstants.fileDropChunkBytes + 16)
        for index in payload.indices {
            payload[index] = UInt8(index % 251)
        }
        let source = try writeSource(named: "blob.bin", contents: payload)
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        let first = try XCTUnwrap(try sender.nextChunk())
        try receiver.handleChunk(first)
        XCTAssertEqual(receiver.inboundProgress?.bytesTransferred, first.byteLength)

        receiver.pauseInboundOnDisconnect()
        XCTAssertNil(receiver.inboundProgress)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.contains { $0.hasSuffix(".part") })

        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        let resumeAccept = try receiver.acceptPending()
        XCTAssertEqual(resumeAccept.resumeOffset, first.byteLength)

        let resumedSender = FileDropEngine(
            storage: DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
        )
        _ = try resumedSender.beginSend(fileURL: source, transferId: offer.transferId)
        try resumedSender.handleAccept(resumeAccept)
        while let chunk = try resumedSender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let saved = try receiver.handleComplete(try resumedSender.completeMessage())
        XCTAssertEqual(try Data(contentsOf: saved), payload)
    }

    func testQuotedFilenameRoundTripsThroughMetaJson() throws {
        let source = try writeSource(named: "say \"hi\".txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        XCTAssertEqual(offer.filename, "say \"hi\".txt")
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        let first = try XCTUnwrap(try sender.nextChunk())
        try receiver.handleChunk(first)

        receiver.pauseInboundOnDisconnect()
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        let resumeAccept = try receiver.acceptPending()
        XCTAssertEqual(resumeAccept.resumeOffset, first.byteLength)
        try sender.handleAccept(resumeAccept)
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let saved = try receiver.handleComplete(try sender.completeMessage())
        XCTAssertEqual(saved.lastPathComponent, "say \"hi\".txt")
        XCTAssertEqual(try Data(contentsOf: saved), Data("hello".utf8))
    }

    func testResumeOffsetContinuesPartialFile() throws {
        var payload = Data(count: MacroidConstants.fileDropChunkBytes + 16)
        for index in payload.indices {
            payload[index] = UInt8(index % 251)
        }
        let source = try writeSource(named: "blob.bin", contents: payload)
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        let firstAccept = try receiver.acceptPending()
        try sender.handleAccept(firstAccept)
        let first = try XCTUnwrap(try sender.nextChunk())
        try receiver.handleChunk(first)
        XCTAssertEqual(receiver.inboundProgress?.bytesTransferred, first.byteLength)

        // Simulate reconnect: new receiver sees the partial temp file.
        let resumed = FileDropEngine(
            storage: DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
        )
        _ = try resumed.handleOffer(offer, senderName: "My Phone")
        let resumeAccept = try resumed.acceptPending()
        XCTAssertEqual(resumeAccept.resumeOffset, first.byteLength)

        let resumedSender = FileDropEngine(
            storage: DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
        )
        _ = try resumedSender.beginSend(fileURL: source, transferId: offer.transferId)
        try resumedSender.handleAccept(resumeAccept)
        while let chunk = try resumedSender.nextChunk() {
            try resumed.handleChunk(chunk)
        }
        let saved = try resumed.handleComplete(try resumedSender.completeMessage())
        XCTAssertEqual(try Data(contentsOf: saved), payload)
    }

    func testAsyncCompleteInboundSavesVerifiedFile() async throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let saved = try await receiver.completeInbound(try sender.completeMessage())
        XCTAssertEqual(saved.lastPathComponent, "hello.txt")
        XCTAssertEqual(try Data(contentsOf: saved), Data("hello".utf8))
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: temp.path)).filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testAsyncChecksumMismatchRejectsAndCleansTemp() async throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let bad = FileDropComplete(
            transferId: offer.transferId,
            sha256: String(repeating: "a", count: 64),
            byteLength: 5
        )
        do {
            _ = try await receiver.completeInbound(bad)
            XCTFail("expected hash mismatch")
        } catch {
            XCTAssertEqual(error as? FileDropError, .hashMismatch)
        }
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testCancelDuringAsyncCompletionDoesNotPublish() async throws {
        try await assertCompletionAborted(cancel: true)
    }

    func testDisconnectDuringAsyncCompletionDoesNotPublish() async throws {
        try await assertCompletionAborted(cancel: false)
    }

    func testChecksumMismatchRejectsAndCleansTemp() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let bad = FileDropComplete(
            transferId: offer.transferId,
            sha256: String(repeating: "a", count: 64),
            byteLength: 5
        )
        XCTAssertThrowsError(try receiver.handleComplete(bad)) { error in
            XCTAssertEqual(error as? FileDropError, .hashMismatch)
        }
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testPathTraversalOfferIsRejected() throws {
        let offer = FileDropOffer(
            filename: "../secret.txt",
            byteLength: 5,
            sha256: "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        XCTAssertThrowsError(try receiver.handleOffer(offer, senderName: "My Phone")) { error in
            XCTAssertEqual(error as? FileDropError, .invalidFilename)
        }
        XCTAssertNil(receiver.pendingIncoming)
    }

    func testCancellationCleansInboundTemp() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello world!!!!".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        if let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let cancel = try XCTUnwrap(receiver.cancelInbound())
        XCTAssertEqual(cancel.transferId, offer.transferId)
        sender.handleCancel(cancel)
        XCTAssertNil(receiver.inboundProgress)
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testOversizedChunkIsRejected() throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        let huge = Data(repeating: 0x61, count: MacroidConstants.maxFileDropChunkBytes + 1)
        let chunk = FileDropChunk.make(
            transferId: offer.transferId,
            index: 0,
            offset: 0,
            bytes: huge
        )
        XCTAssertThrowsError(try receiver.handleChunk(chunk)) { error in
            XCTAssertEqual(error as? FileDropError, .invalidChunk)
        }
    }

    func testSymlinkPartFileIsRejected() throws {
        let offer = FileDropOffer(
            transferId: LowercaseUUID(string: "11111111-1111-4111-8111-111111111101")!,
            filename: "hello.txt",
            byteLength: 5,
            sha256: "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        let outside = root.appendingPathComponent("outside.txt")
        try Data("secret".utf8).write(to: outside)
        let part = temp.appendingPathComponent("\(offer.transferId.description).part")
        try FileManager.default.createSymbolicLink(at: part, withDestinationURL: outside)
        XCTAssertThrowsError(try receiver.acceptPending()) { error in
            XCTAssertEqual(error as? FileDropError, .ioFailure)
        }
        XCTAssertEqual(try String(contentsOf: outside, encoding: .utf8), "secret")
    }

    func testStaleTempFilesAreRemoved() throws {
        let stale = temp.appendingPathComponent("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.part")
        try Data("old".utf8).write(to: stale)
        try FileManager.default.setAttributes(
            [.modificationDate: Date().addingTimeInterval(-90_000)],
            ofItemAtPath: stale.path
        )
        receiver.cleanupStaleTemps(maxAge: 60)
        XCTAssertFalse(FileManager.default.fileExists(atPath: stale.path))
    }

    func testCollisionSafeSave() throws {
        try Data("old".utf8).write(to: downloads.appendingPathComponent("hello.txt"))
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let saved = try receiver.handleComplete(try sender.completeMessage())
        XCTAssertEqual(saved.lastPathComponent, "hello (1).txt")
    }

    private func writeSource(named: String, contents: Data) throws -> URL {
        let url = root.appendingPathComponent(named)
        try contents.write(to: url)
        return url
    }

    private func assertCompletionAborted(cancel: Bool) async throws {
        let source = try writeSource(named: "hello.txt", contents: Data("hello".utf8))
        let offer = try sender.beginSend(fileURL: source)
        _ = try receiver.handleOffer(offer, senderName: "My Phone")
        try sender.handleAccept(try receiver.acceptPending())
        while let chunk = try sender.nextChunk() {
            try receiver.handleChunk(chunk)
        }
        let complete = try sender.completeMessage()
        let gate = VerificationGate()
        receiver.inboundCompletionVerificationGate = {
            await gate.pause()
        }
        let receiver = self.receiver!
        let completion = Task {
            try await receiver.completeInbound(complete)
        }
        await gate.waitUntilPaused()
        if cancel {
            _ = receiver.cancelInbound()
        } else {
            receiver.pauseInboundOnDisconnect()
        }
        await gate.release()
        do {
            _ = try await completion.value
            XCTFail("expected completion to abort")
        } catch {
            XCTAssertEqual(error as? FileDropError, .cancelled)
        }
        XCTAssertNil(receiver.lastSavedURL)
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".json") }.isEmpty)
    }
}

private actor VerificationGate {
    private var paused = false
    private var pauseWaiters: [CheckedContinuation<Void, Never>] = []
    private var releaseContinuation: CheckedContinuation<Void, Never>?

    func pause() async {
        paused = true
        let waiters = pauseWaiters
        pauseWaiters.removeAll()
        waiters.forEach { $0.resume() }
        await withCheckedContinuation { continuation in
            releaseContinuation = continuation
        }
    }

    func waitUntilPaused() async {
        if paused { return }
        await withCheckedContinuation { continuation in
            pauseWaiters.append(continuation)
        }
    }

    func release() {
        releaseContinuation?.resume()
        releaseContinuation = nil
    }
}
