import Foundation
import XCTest
@testable import MacroidApp
@testable import MacroidProtocol
import MacroidTransport

@MainActor
final class FileDropNotificationTests: XCTestCase {
    private var root: URL!
    private var downloads: URL!
    private var temp: URL!
    private var engine: FileDropEngine!
    private var senderEngine: FileDropEngine!

    override func setUpWithError() throws {
        root = FileManager.default.temporaryDirectory.appendingPathComponent(
            "macroid-filedrop-notify-\(UUID().uuidString)",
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

    func testIncomingOfferPostsNotificationAndBadgesMenuBar() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let model = makeModel(presenter: presenter)
        XCTAssertEqual(model.menuBarSymbol, model.status.menuBarSymbol)

        let offer = try makeOffer(named: "photo.jpg", contents: Data("abcd".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offer))

        XCTAssertEqual(model.pendingFileDrop?.sanitizedFilename, "photo.jpg")
        XCTAssertEqual(presenter.presented.count, 1)
        XCTAssertEqual(presenter.presented.first?.filename, "photo.jpg")
        XCTAssertEqual(presenter.presented.first?.transferId, offer.transferId.description)
        XCTAssertEqual(presenter.presented.first?.senderName, "Paired device")
        XCTAssertTrue(presenter.authorizationRequested)
        XCTAssertEqual(model.menuBarSymbol, SyncStatus.pendingFileDropMenuBarSymbol)
        XCTAssertEqual(model.status.menuBarSymbol(pendingFileDrop: true), "arrow.down.circle.fill")
    }

    func testNotificationAcceptClearsOfferAndDismissesBanner() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        let offer = try makeOffer(named: "notes.txt", contents: Data("hello".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offer))

        presenter.simulateAccept()
        try await waitUntil { model.pendingFileDrop == nil }

        XCTAssertNil(model.pendingFileDrop)
        XCTAssertNotNil(model.fileDropProgress)
        XCTAssertGreaterThanOrEqual(presenter.dismissCount, 1)
        XCTAssertEqual(sender.envelopes.last?.type, .fileDropAccept)
        XCTAssertEqual(model.menuBarSymbol, model.status.menuBarSymbol)
    }

    func testNotificationDeclineClearsOfferAndDismissesBanner() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        let offer = try makeOffer(named: "notes.txt", contents: Data("hello".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offer))

        presenter.simulateDecline()
        try await waitUntil { model.pendingFileDrop == nil }

        XCTAssertNil(model.pendingFileDrop)
        XCTAssertEqual(model.lastActionMessage, "Declined the incoming file.")
        XCTAssertGreaterThanOrEqual(presenter.dismissCount, 1)
        XCTAssertEqual(sender.envelopes.last?.type, .fileDropAccept)
    }

    func testCompletionChipAutoDismisses() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let model = makeModel(presenter: presenter, completionDelay: 0.05)
        let offer = try makeOffer(named: "hello.txt", contents: Data("hello".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offer))
        await model.acceptIncomingFileDrop()
        try senderEngine.handleAccept(
            FileDropAccept(transferId: offer.transferId, accepted: true, resumeOffset: 0)
        )
        while let chunk = try senderEngine.nextChunk() {
            await model.dispatchFileDrop(try envelope(type: .fileDropChunk, payload: chunk))
        }
        await model.dispatchFileDrop(try envelope(type: .fileDropComplete, payload: try senderEngine.completeMessage()))

        XCTAssertEqual(model.lastReceivedFileName, "hello.txt")
        XCTAssertEqual(model.lastReceivedFileURL?.lastPathComponent, "hello.txt")
        try await waitUntil(timeoutNanoseconds: 500_000_000) { model.lastReceivedFileName == nil }
        XCTAssertNil(model.lastReceivedFileName)
        XCTAssertNil(model.lastReceivedFileURL)
    }

    func testStaleNotificationAcceptDoesNotAcceptNewerOffer() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        let offerA = try makeOffer(named: "first.txt", contents: Data("aaaa".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerA))
        await model.declineIncomingFileDrop()
        XCTAssertThrowsError(
            try senderEngine.handleAccept(
                FileDropAccept(transferId: offerA.transferId, accepted: false, resumeOffset: 0, reason: "user_declined")
            )
        )

        let offerB = try makeOffer(named: "second.txt", contents: Data("bbbb".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerB))
        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offerB.transferId)

        presenter.simulateAccept(transferId: offerA.transferId.description)
        try await Task.sleep(nanoseconds: 50_000_000)

        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offerB.transferId)
        XCTAssertNil(model.fileDropProgress)
        XCTAssertEqual(presenter.currentTransferId, offerB.transferId.description)
        XCTAssertFalse(sender.envelopes.contains { envelope in
            envelope.type == .fileDropAccept && envelopeAccepts(envelope, transferId: offerB.transferId)
        })
    }

    func testStaleNotificationDeclineDoesNotDeclineNewerOffer() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let sender = RecordingSender()
        let model = makeModel(presenter: presenter, sender: sender)
        let offerA = try makeOffer(named: "first.txt", contents: Data("aaaa".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerA))
        await model.declineIncomingFileDrop()
        XCTAssertThrowsError(
            try senderEngine.handleAccept(
                FileDropAccept(transferId: offerA.transferId, accepted: false, resumeOffset: 0, reason: "user_declined")
            )
        )

        let offerB = try makeOffer(named: "second.txt", contents: Data("bbbb".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerB))

        presenter.simulateDecline(transferId: offerA.transferId.description)
        try await Task.sleep(nanoseconds: 50_000_000)

        XCTAssertEqual(model.pendingFileDrop?.sanitizedFilename, "second.txt")
        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offerB.transferId)
        XCTAssertEqual(presenter.currentTransferId, offerB.transferId.description)
    }

    func testAuthorizationWaitDoesNotPostBannerAfterDisconnect() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let gate = NotificationAuthGate()
        presenter.authorizationGate = { await gate.pause() }
        let model = makeModel(presenter: presenter)
        let offer = try makeOffer(named: "ghost.txt", contents: Data("ghost".utf8))

        let offerEnvelope = try envelope(type: .fileDropOffer, payload: offer)
        let handling = Task { @MainActor in
            await model.dispatchFileDrop(offerEnvelope)
        }
        await gate.waitUntilPaused()
        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offer.transferId)
        await model.handleSessionEvent(
            .disconnected(
                deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!,
                reason: .peerClosed
            )
        )
        await gate.release()
        await handling.value

        XCTAssertNil(model.pendingFileDrop)
        XCTAssertTrue(presenter.presented.isEmpty)
    }

    func testAuthorizationWaitDoesNotOverwriteNewerOfferBanner() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let gate = NotificationAuthGate()
        presenter.authorizationGate = { await gate.pause() }
        let model = makeModel(presenter: presenter)
        let offerA = try makeOffer(named: "first.txt", contents: Data("aaaa".utf8))

        let offerAEnvelope = try envelope(type: .fileDropOffer, payload: offerA)
        let handlingA = Task { @MainActor in
            await model.dispatchFileDrop(offerAEnvelope)
        }
        await gate.waitUntilPaused()
        await model.declineIncomingFileDrop()
        XCTAssertThrowsError(
            try senderEngine.handleAccept(
                FileDropAccept(transferId: offerA.transferId, accepted: false, resumeOffset: 0, reason: "user_declined")
            )
        )

        presenter.authorizationGate = nil
        let offerB = try makeOffer(named: "second.txt", contents: Data("bbbb".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerB))
        XCTAssertEqual(presenter.presented.map(\.filename), ["second.txt"])

        await gate.release()
        await handlingA.value

        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offerB.transferId)
        XCTAssertEqual(presenter.presented.map(\.filename), ["second.txt"])
        XCTAssertEqual(presenter.currentTransferId, offerB.transferId.description)
    }

    func testDisconnectDismissDoesNotClearNewerOfferBanner() async throws {
        let presenter = FakeFileDropNotificationPresenter()
        let model = makeModel(presenter: presenter)
        let offerA = try makeOffer(named: "first.txt", contents: Data("aaaa".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerA))
        await model.handleSessionEvent(
            .disconnected(
                deviceId: LowercaseUUID(string: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")!,
                reason: .peerClosed
            )
        )
        XCTAssertThrowsError(
            try senderEngine.handleAccept(
                FileDropAccept(transferId: offerA.transferId, accepted: false, resumeOffset: 0, reason: "busy")
            )
        )

        let offerB = try makeOffer(named: "second.txt", contents: Data("bbbb".utf8))
        await model.dispatchFileDrop(try envelope(type: .fileDropOffer, payload: offerB))
        await presenter.dismissIncomingFileDrop(matching: offerA.transferId.description)

        XCTAssertEqual(model.pendingFileDrop?.offer.transferId, offerB.transferId)
        XCTAssertEqual(presenter.currentTransferId, offerB.transferId.description)
    }

    private func envelopeAccepts(_ envelope: AnyEnvelope, transferId: LowercaseUUID) -> Bool {
        (try? EnvelopePayload.decode(FileDropAccept.self, from: envelope))?.transferId == transferId
            && (try? EnvelopePayload.decode(FileDropAccept.self, from: envelope))?.accepted == true
    }

    private func waitUntil(
        timeoutNanoseconds: UInt64 = 1_000_000_000,
        _ predicate: @escaping () -> Bool
    ) async throws {
        let start = DispatchTime.now().uptimeNanoseconds
        while !predicate() {
            if DispatchTime.now().uptimeNanoseconds - start > timeoutNanoseconds {
                XCTFail("timed out waiting for condition")
                return
            }
            try await Task.sleep(nanoseconds: 10_000_000)
        }
    }

    private func makeOffer(named filename: String, contents: Data) throws -> FileDropOffer {
        let source = root.appendingPathComponent(filename)
        try contents.write(to: source)
        return try senderEngine.beginSend(fileURL: source)
    }

    private func makeModel(
        presenter: FakeFileDropNotificationPresenter,
        sender: RecordingSender = RecordingSender(),
        completionDelay: TimeInterval = 8
    ) -> AppModel {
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
            sender: sender,
            fileDrop: engine,
            fileDropNotificationPresenter: presenter,
            fileDropCompletionDismissDelay: completionDelay,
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

private actor NotificationAuthGate {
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
