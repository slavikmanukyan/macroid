import Foundation
@testable import MacroidClipboard

/// In-memory pasteboard for deterministic unit tests.
final class FakePasteboard: PasteboardAccessing, @unchecked Sendable {
    private let lock = NSLock()
    private var storedChangeCount = 0
    private var storedTypes: [String] = []
    private var storedStrings: [String: String] = [:]
    private var storedData: [String: Data] = [:]

    var changeCount: Int {
        lock.lock()
        defer { lock.unlock() }
        return storedChangeCount
    }

    var typeIdentifiers: [String] {
        lock.lock()
        defer { lock.unlock() }
        return storedTypes
    }

    func string(forType type: String) -> String? {
        lock.lock()
        defer { lock.unlock() }
        return storedStrings[type]
    }

    func data(forType type: String) -> Data? {
        lock.lock()
        defer { lock.unlock() }
        return storedData[type]
    }

    @discardableResult
    func clearContents() -> Int {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedTypes = []
        storedStrings = [:]
        storedData = [:]
        return storedChangeCount
    }

    @discardableResult
    func setString(_ string: String, forType type: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        storedStrings[type] = string
        if !storedTypes.contains(type) {
            storedTypes.append(type)
        }
        storedChangeCount += 1
        return true
    }

    @discardableResult
    func setData(_ data: Data, forType type: String) -> Bool {
        lock.lock()
        defer { lock.unlock() }
        storedData[type] = data
        if !storedTypes.contains(type) {
            storedTypes.append(type)
        }
        storedChangeCount += 1
        return true
    }

    /// Simulate a user copy, optionally advertising extra marker types.
    func simulateLocalCopy(_ text: String, extraTypes: [String] = []) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [PasteboardTypes.utf8PlainText: text]
        storedData = [:]
        storedTypes = [PasteboardTypes.utf8PlainText] + extraTypes
    }

    func simulateLocalImage(_ data: Data, mimeType: String = PasteboardTypes.png, extraTypes: [String] = []) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [:]
        storedData = [mimeType: data]
        storedTypes = [mimeType] + extraTypes
    }

    /// Simulate an app that puts both UTF-8 text and a preview image on the pasteboard.
    func simulateLocalCopyWithPreviewImage(_ text: String, image: Data, mimeType: String = PasteboardTypes.png) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [PasteboardTypes.utf8PlainText: text]
        storedData = [mimeType: image]
        storedTypes = [PasteboardTypes.utf8PlainText, mimeType]
    }

    /// Advertise marker types without a readable string (concealed items).
    func simulateMarkerOnly(types: [String]) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [:]
        storedData = [:]
        storedTypes = types
    }
}

final class MutableOriginAppProvider: OriginAppProviding, @unchecked Sendable {
    private let lock = NSLock()
    private var bundleId: String?

    init(_ bundleId: String? = nil) {
        self.bundleId = bundleId
    }

    func set(_ bundleId: String?) {
        lock.lock()
        self.bundleId = bundleId
        lock.unlock()
    }

    func currentOriginApp() -> String? {
        lock.lock()
        defer { lock.unlock() }
        return bundleId
    }
}

final class RecordingClock: @unchecked Sendable {
    private let lock = NSLock()
    private var current: Date

    init(_ start: Date = Date(timeIntervalSince1970: 1_000)) {
        self.current = start
    }

    func now() -> Date {
        lock.lock()
        defer { lock.unlock() }
        return current
    }

    func advance(by seconds: TimeInterval) {
        lock.lock()
        current = current.addingTimeInterval(seconds)
        lock.unlock()
    }

    func set(_ date: Date) {
        lock.lock()
        current = date
        lock.unlock()
    }
}
