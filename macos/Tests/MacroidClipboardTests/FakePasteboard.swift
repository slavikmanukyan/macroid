import Foundation
@testable import MacroidClipboard

/// In-memory pasteboard for deterministic unit tests.
final class FakePasteboard: PasteboardAccessing, @unchecked Sendable {
    private let lock = NSLock()
    private var storedChangeCount = 0
    private var storedTypes: [String] = []
    private var storedStrings: [String: String] = [:]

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

    @discardableResult
    func clearContents() -> Int {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedTypes = []
        storedStrings = [:]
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

    /// Simulate a user copy, optionally advertising extra marker types.
    func simulateLocalCopy(_ text: String, extraTypes: [String] = []) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [PasteboardTypes.utf8PlainText: text]
        storedTypes = [PasteboardTypes.utf8PlainText] + extraTypes
    }

    /// Advertise marker types without a readable string (concealed items).
    func simulateMarkerOnly(types: [String]) {
        lock.lock()
        defer { lock.unlock() }
        storedChangeCount += 1
        storedStrings = [:]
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
