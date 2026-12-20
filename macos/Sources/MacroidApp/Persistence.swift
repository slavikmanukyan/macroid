import AppKit
import Foundation
import MacroidProtocol
import ServiceManagement

protocol SettingsStoring: Sendable {
    func load() -> AppSettings
    func save(_ settings: AppSettings)
    func loadDeviceId() -> LowercaseUUID
    func saveDeviceId(_ id: LowercaseUUID)
}

protocol PeerMetadataStoring: Sendable {
    func load() -> [PairedPeer]
    func save(_ peers: [PairedPeer])
}

protocol LaunchAtLoginControlling: Sendable {
    var isEnabled: Bool { get }
    func setEnabled(_ enabled: Bool) throws
}

protocol PasteboardReading: Sendable {
    func currentText() -> String?
}

final class UserDefaultsSettingsStore: SettingsStoring, @unchecked Sendable {
    private let defaults: UserDefaults
    private let autoSyncKey = "dev.macroid.settings.autoSync"
    private let portKey = "dev.macroid.settings.serverPort"
    private let launchKey = "dev.macroid.settings.launchAtLogin"
    private let mirroredNotificationsKey = "dev.macroid.settings.showMirroredNotifications"
    private let allowedActionsKey = "dev.macroid.settings.allowedActions"
    private let deviceIdKey = "dev.macroid.settings.deviceId"
    private let mediaKey = "dev.macroid.settings.syncMedia"
    private let maxImageBytesKey = "dev.macroid.settings.maxImageBytes"
    private let maxImageDimensionKey = "dev.macroid.settings.maxImageDimension"
    private let allowScreenViewKey = "dev.macroid.settings.allowScreenView"
    private let allowPhoneTerminalKey = "dev.macroid.settings.allowPhoneTerminal"
    private let allowScreenControlKey = "dev.macroid.settings.allowScreenControl"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    func load() -> AppSettings {
        let autoSync = defaults.object(forKey: autoSyncKey) as? Bool ?? AppSettings.default.autoSync
        let storedPort = defaults.object(forKey: portKey) as? Int ?? AppSettings.default.serverPort
        let launch = defaults.object(forKey: launchKey) as? Bool ?? AppSettings.default.launchAtLogin
        let media = defaults.object(forKey: mediaKey) as? Bool ?? AppSettings.default.syncMedia
        let maxBytes = defaults.object(forKey: maxImageBytesKey) as? Int ?? AppSettings.default.maxImageBytes
        let maxDimension = defaults.object(forKey: maxImageDimensionKey) as? Int ?? AppSettings.default.maxImageDimension
        let mirrored = defaults.object(forKey: mirroredNotificationsKey) as? Bool
            ?? AppSettings.default.showMirroredNotifications
        let allowed = defaults.stringArray(forKey: allowedActionsKey) ?? AppSettings.default.allowedActions
        let allowScreenView = defaults.object(forKey: allowScreenViewKey) as? Bool
            ?? AppSettings.default.allowScreenView
        let allowPhoneTerminal = defaults.object(forKey: allowPhoneTerminalKey) as? Bool
            ?? AppSettings.default.allowPhoneTerminal
        let allowScreenControl = defaults.object(forKey: allowScreenControlKey) as? Bool
            ?? AppSettings.default.allowScreenControl
        return AppSettings(
            autoSync: autoSync,
            serverPort: AppSettings.sanitizedPort(storedPort),
            launchAtLogin: launch,
            showMirroredNotifications: mirrored,
            syncMedia: media,
            maxImageBytes: AppSettings.sanitizedImageBytes(maxBytes),
            maxImageDimension: AppSettings.sanitizedImageDimension(maxDimension),
            allowedActions: allowed,
            allowScreenView: allowScreenView,
            allowPhoneTerminal: allowPhoneTerminal,
            allowScreenControl: allowScreenControl
        )
    }

    func save(_ settings: AppSettings) {
        defaults.set(settings.autoSync, forKey: autoSyncKey)
        defaults.set(AppSettings.sanitizedPort(settings.serverPort), forKey: portKey)
        defaults.set(settings.launchAtLogin, forKey: launchKey)
        defaults.set(settings.showMirroredNotifications, forKey: mirroredNotificationsKey)
        defaults.set(settings.syncMedia, forKey: mediaKey)
        defaults.set(AppSettings.sanitizedImageBytes(settings.maxImageBytes), forKey: maxImageBytesKey)
        defaults.set(AppSettings.sanitizedImageDimension(settings.maxImageDimension), forKey: maxImageDimensionKey)
        defaults.set(settings.allowedActions, forKey: allowedActionsKey)
        defaults.set(settings.allowScreenView, forKey: allowScreenViewKey)
        defaults.set(settings.allowPhoneTerminal, forKey: allowPhoneTerminalKey)
        defaults.set(settings.allowScreenControl, forKey: allowScreenControlKey)
    }

    func loadDeviceId() -> LowercaseUUID {
        if let raw = defaults.string(forKey: deviceIdKey), let parsed = LowercaseUUID(string: raw) {
            return parsed
        }
        let generated = LowercaseUUID()
        saveDeviceId(generated)
        return generated
    }

    func saveDeviceId(_ id: LowercaseUUID) {
        defaults.set(id.description, forKey: deviceIdKey)
    }
}

final class UserDefaultsPeerMetadataStore: PeerMetadataStoring, @unchecked Sendable {
    private let defaults: UserDefaults
    private let key = "dev.macroid.peers.metadata"

    init(defaults: UserDefaults = .standard) {
        self.defaults = defaults
    }

    func load() -> [PairedPeer] {
        guard let data = defaults.data(forKey: key) else { return [] }
        return (try? MacroidJSON.decode([PairedPeer].self, from: data)) ?? []
    }

    func save(_ peers: [PairedPeer]) {
        guard let data = try? MacroidJSON.encode(peers) else { return }
        defaults.set(data, forKey: key)
    }
}

/// Launch-at-login hook. Registration can fail for unsigned SPM builds; the preference still persists.
struct SMAppLaunchAtLoginController: LaunchAtLoginControlling {
    var isEnabled: Bool {
        SMAppService.mainApp.status == .enabled
    }

    func setEnabled(_ enabled: Bool) throws {
        if enabled {
            if SMAppService.mainApp.status != .enabled {
                try SMAppService.mainApp.register()
            }
        } else if SMAppService.mainApp.status == .enabled {
            try SMAppService.mainApp.unregister()
        }
    }
}

struct SystemPasteboardReader: PasteboardReading {
    func currentText() -> String? {
        NSPasteboard.general.string(forType: .string)
    }
}
