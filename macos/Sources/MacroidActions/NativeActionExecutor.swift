import AppKit
import CoreAudio
import Darwin
import Foundation
import MacroidProtocol

/// Production handlers. Unit tests must not construct this type.
public struct NativeActionExecutor: ActionExecuting {
    public init() {}

    public func execute(_ action: QuickAction, args: ActionArgs?) throws {
        switch action {
        case .lockMac:
            try ScreenLocker.lock()
        case .pauseMedia:
            MediaKeyTap.playPause()
        case .openUrl:
            try openURL(args?.url)
        case .toggleMute:
            try OutputMuteToggler.toggle()
        }
    }

    private func openURL(_ raw: String?) throws {
        guard let raw, let url = ActionURL.canonicalHTTPURL(raw) else {
            throw ActionExecutionError.invalidURL
        }
        let opened = NSWorkspace.shared.open(url)
        if !opened {
            throw ActionExecutionError.handlerFailed
        }
    }
}

enum ScreenLocker {
    static func lock() throws {
        let path = "/System/Library/PrivateFrameworks/login.framework/Versions/Current/login"
        guard let handle = dlopen(path, RTLD_LAZY) else {
            throw ActionExecutionError.handlerFailed
        }
        defer { dlclose(handle) }
        guard let symbol = dlsym(handle, "SACLockScreenImmediate") else {
            throw ActionExecutionError.handlerFailed
        }
        typealias LockFn = @convention(c) () -> Int32
        let lock = unsafeBitCast(symbol, to: LockFn.self)
        _ = lock()
    }
}

enum MediaKeyTap {
    /// NX_KEYTYPE_PLAY
    private static let playKey: Int32 = 16

    static func playPause() {
        post(playKey, down: true)
        post(playKey, down: false)
    }

    private static func post(_ key: Int32, down: Bool) {
        let flags = NSEvent.ModifierFlags(rawValue: down ? 0xa00 : 0xb00)
        let data1 = Int((key << 16) | ((down ? 0xa : 0xb) << 8))
        guard let event = NSEvent.otherEvent(
            with: .systemDefined,
            location: .zero,
            modifierFlags: flags,
            timestamp: 0,
            windowNumber: 0,
            context: nil,
            subtype: 8,
            data1: data1,
            data2: -1
        ) else {
            return
        }
        event.cgEvent?.post(tap: .cghidEventTap)
    }
}

enum OutputMuteToggler {
    static func toggle() throws {
        let device = try defaultOutputDevice()
        let muted = try isMuted(device)
        try setMuted(device, muted: !muted)
    }

    private static func defaultOutputDevice() throws -> AudioDeviceID {
        var device = AudioDeviceID(0)
        var size = UInt32(MemoryLayout<AudioDeviceID>.size)
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioHardwarePropertyDefaultOutputDevice,
            mScope: kAudioObjectPropertyScopeGlobal,
            mElement: kAudioObjectPropertyElementMain
        )
        let status = AudioObjectGetPropertyData(
            AudioObjectID(kAudioObjectSystemObject),
            &address,
            0,
            nil,
            &size,
            &device
        )
        guard status == noErr, device != 0 else {
            throw ActionExecutionError.handlerFailed
        }
        return device
    }

    private static func isMuted(_ device: AudioDeviceID) throws -> Bool {
        var muted: UInt32 = 0
        var size = UInt32(MemoryLayout<UInt32>.size)
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyMute,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        let status = AudioObjectGetPropertyData(device, &address, 0, nil, &size, &muted)
        guard status == noErr else {
            throw ActionExecutionError.handlerFailed
        }
        return muted != 0
    }

    private static func setMuted(_ device: AudioDeviceID, muted: Bool) throws {
        var value: UInt32 = muted ? 1 : 0
        let size = UInt32(MemoryLayout<UInt32>.size)
        var address = AudioObjectPropertyAddress(
            mSelector: kAudioDevicePropertyMute,
            mScope: kAudioDevicePropertyScopeOutput,
            mElement: kAudioObjectPropertyElementMain
        )
        let status = AudioObjectSetPropertyData(device, &address, 0, nil, size, &value)
        guard status == noErr else {
            throw ActionExecutionError.handlerFailed
        }
    }
}
