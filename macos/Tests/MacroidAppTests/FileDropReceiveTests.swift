import Foundation
import XCTest
@testable import MacroidApp
@testable import MacroidProtocol
import MacroidTransport

@MainActor
final class FileDropReceiveTests: XCTestCase {
    private var root: URL!
    private var downloads: URL!
    private var temp: URL!
    private var engine: FileDropEngine!
    private var senderEngine: FileDropEngine!

    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent(
            "macroid-app-filedrop-\(UUID().uuidString)",
            isDirectory: true
        )
        downloads = root.appendingPathComponent("Downloads", isDirectory: true)
        temp = root.appendingPathComponent("tmp", isDirectory: true)
        try FileManager.default.createDirectory(at: downloads, withIntermediateDirectories: true)
        try FileManager.default.createDirectory(at: temp, withIntermediateDirectories: true)
        let storage = DirectoryFileDropStorage(downloadsDirectory: downloads, temporaryDirectory: temp)
        engine = FileDropEngine(storage: storage)
        senderEngine = FileDropEngine(storage: storage)
    }

    override func tearDownWithError() throws {
        try? FileManager.default.removeItem(at: root)
    }

    func testReceiveCompleteSavesVerifiedFile() async throws {
        let model = makeModel()
        let prepared = try await receiveUntilComplete(model: model, contents: Data("hello".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropComplete, payload: prepared.complete))

        XCTAssertEqual(model.lastReceivedFileName, "hello.txt")
        XCTAssertEqual(model.lastActionMessage, "Received hello.txt and saved it to Downloads.")
        XCTAssertNil(model.fileDropProgress)
        XCTAssertNil(model.lastError)
        let saved = downloads.appendingPathComponent("hello.txt")
        XCTAssertEqual(try Data(contentsOf: saved), Data("hello".utf8))
    }

    func testReceiveChecksumMismatchCleansTempAndReportsError() async throws {
        let model = makeModel()
        let prepared = try await receiveUntilComplete(model: model, contents: Data("hello".utf8))
        let bad = FileDropComplete(
            transferId: prepared.offer.transferId,
            sha256: String(repeating: "b", count: 64),
            byteLength: prepared.offer.byteLength
        )
        await model.dispatchFileDrop(try envelope(type: .fileDropComplete, payload: bad))

        XCTAssertNil(model.lastReceivedFileName)
        XCTAssertEqual(model.lastError, "The received file failed SHA-256 verification and was discarded.")
        XCTAssertNil(model.fileDropProgress)
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testCancelDuringReceiveCompletionDoesNotPublish() async throws {
        let model = makeModel()
        let prepared = try await receiveUntilComplete(model: model, contents: Data("hello".utf8))
        let gate = AppVerificationGate()
        engine.inboundCompletionVerificationGate = {
            await gate.pause()
        }

        let completeEnvelope = try envelope(type: .fileDropComplete, payload: prepared.complete)
        let completion = Task { @MainActor in
            await model.dispatchFileDrop(completeEnvelope)
        }
        await gate.waitUntilPaused()
        await model.cancelFileDrop()
        await gate.release()
        await completion.value

        XCTAssertNil(model.lastReceivedFileName)
        XCTAssertNil(model.fileDropProgress)
        XCTAssertEqual(model.lastActionMessage, "File transfer cancelled.")
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    func testDisconnectDuringReceiveCompletionDoesNotPublish() async throws {
        let model = makeModel()
        let prepared = try await receiveUntilComplete(model: model, contents: Data("hello".utf8))
        let gate = AppVerificationGate()
        engine.inboundCompletionVerificationGate = {
            await gate.pause()
        }

        let completeEnvelope = try envelope(type: .fileDropComplete, payload: prepared.complete)
        let completion = Task { @MainActor in
            await model.dispatchFileDrop(completeEnvelope)
        }
        await gate.waitUntilPaused()
        await model.handleSessionEvent(
            .disconnected(
                deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!,
                reason: .peerClosed
            )
        )
        await gate.release()
        await completion.value

        XCTAssertNil(model.lastReceivedFileName)
        XCTAssertTrue((try FileManager.default.contentsOfDirectory(atPath: downloads.path)).isEmpty)
        let leftovers = try FileManager.default.contentsOfDirectory(atPath: temp.path)
        XCTAssertTrue(leftovers.filter { $0.hasSuffix(".part") }.isEmpty)
    }

    private func receiveUntilComplete(model: AppModel, contents: Data) async throws -> (offer: FileDropOffer, complete: FileDropComplete) {
        let source = root.appendingPathComponent("hello.txt")
        try contents.write(to: source)
        let offer = try senderEngine.beginSend(fileURL: source, mimeType: "text/plain")
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offer))
        XCTAssertEqual(model.pendingFileDrop?.sanitizedFilename, "hello.txt")
        await model.acceptIncomingFileDrop()
        try senderEngine.handleAccept(
            FileDropAccept(transferId: offer.transferId, accepted: true, resumeOffset: 0)
        )
        while let chunk = try senderEngine.nextChunk() {
            await model.dispatchFileDrop(try envelope(type: .fileDropChunk, payload: chunk))
        }
        return (offer, try senderEngine.completeMessage())
    }

    private func makeModel() -> AppModel {
        AppModel(
            discovery: OnlineDiscovery(),
            clipboard: MockClipboard(),
            pairing: nil,
            server: nil,
            tokenStore: InMemoryTokenStore(),
            metadataStore: InMemoryPeerMetadataStore(),
            settingsStore: InMemorySettingsStore(),
            launchAtLogin: NoOpLaunchAtLoginController(),
            pasteboardReader: StaticPasteboardReader(text: nil),
            sender: RecordingSender(),
            fileDrop: engine,
            deviceName: "Mac"
        )
    }

    private func envelope<T: Encodable>(type: MessageType, payload: T) throws -> AnyEnvelope {
        AnyEnvelope(
            type: type,
            sourceDeviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!,
            payload: try EnvelopePayload.encode(payload)
        )
    }
}

private actor AppVerificationGate {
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
