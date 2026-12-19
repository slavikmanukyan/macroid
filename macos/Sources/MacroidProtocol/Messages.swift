import Foundation

public enum Platform: String, Codable, Sendable {
    case macos
    case android
}

public struct DeviceHello: Codable, Sendable, Equatable {
    public var deviceId: LowercaseUUID
    public var deviceName: String
    public var platform: Platform
    public var appVersion: String
    public var protocolVersion: Int
    public var capabilities: [String]
    public var limits: Limits?

    public struct Limits: Codable, Sendable, Equatable {
        public var maxClipboardBytes: Int
        public var maxFileDropBytes: Int?

        public init(
            maxClipboardBytes: Int = MacroidConstants.maxClipboardBytes,
            maxFileDropBytes: Int? = MacroidConstants.maxFileDropBytes
        ) {
            self.maxClipboardBytes = maxClipboardBytes
            self.maxFileDropBytes = maxFileDropBytes
        }
    }

    public init(
        deviceId: LowercaseUUID,
        deviceName: String,
        platform: Platform,
        appVersion: String,
        protocolVersion: Int = MacroidConstants.protocolVersion,
        capabilities: [String],
        limits: Limits? = Limits()
    ) {
        self.deviceId = deviceId
        self.deviceName = deviceName
        self.platform = platform
        self.appVersion = appVersion
        self.protocolVersion = protocolVersion
        self.capabilities = capabilities
        self.limits = limits
    }

    public static let v1Capabilities = [
        "action.invoke",
        "clipboard.request",
        "clipboard.sensitive",
        "clipboard.text",
        "file.drop",
        "notification.mirror"
    ]

    public static let notificationMirror = "notification.mirror"
}

public struct ClipboardUpdate: Codable, Sendable, Equatable {
    public var mimeType: String
    public var text: String
    public var sha256: String
    public var byteLength: Int
    public var originApp: String?
    public var sensitive: Bool?

    public init(
        mimeType: String = "text/plain",
        text: String,
        sha256: String,
        byteLength: Int,
        originApp: String? = nil,
        sensitive: Bool? = nil
    ) {
        self.mimeType = mimeType
        self.text = text
        self.sha256 = sha256
        self.byteLength = byteLength
        self.originApp = originApp
        self.sensitive = sensitive
    }

    /// Build an update from UTF-8 text, filling `sha256` and `byteLength`.
    public static func utf8Text(_ text: String, originApp: String? = nil, sensitive: Bool? = nil) throws -> ClipboardUpdate {
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        return ClipboardUpdate(
            text: text,
            sha256: snapshot.sha256,
            byteLength: snapshot.byteLength,
            originApp: originApp,
            sensitive: sensitive
        )
    }

    public func validateInvariants() throws {
        guard mimeType == "text/plain" else {
            throw MacroidProtocolError.unsupportedMime(mimeType)
        }
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength == byteLength else {
            throw MacroidProtocolError.byteLengthMismatch
        }
        guard snapshot.sha256 == sha256 else {
            throw MacroidProtocolError.hashMismatch
        }
    }
}

public enum ClipboardAckStatus: String, Codable, Sendable {
    case applied
    case duplicate
    case rejected
}

public struct ClipboardAck: Codable, Sendable, Equatable {
    public var messageId: LowercaseUUID
    public var status: ClipboardAckStatus
    public var reason: String?

    public init(messageId: LowercaseUUID, status: ClipboardAckStatus, reason: String? = nil) {
        self.messageId = messageId
        self.status = status
        self.reason = reason
    }
}

public struct ClipboardRequest: Codable, Sendable, Equatable {
    public var mimeTypes: [String]?

    public init(mimeTypes: [String]? = ["text/plain"]) {
        self.mimeTypes = mimeTypes
    }
}

public struct Heartbeat: Codable, Sendable, Equatable {
    public var nonce: LowercaseUUID
    public var sentAt: Date?

    public init(nonce: LowercaseUUID = LowercaseUUID(), sentAt: Date? = Date()) {
        self.nonce = nonce
        self.sentAt = sentAt
    }
}

public struct PairingQR: Codable, Sendable, Equatable {
    public var version: Int
    public var host: String
    public var port: Int
    public var pairingCode: String
    public var deviceId: LowercaseUUID
    public var expiresAt: Date?

    public init(
        version: Int = MacroidConstants.protocolVersion,
        host: String,
        port: Int = MacroidConstants.defaultPort,
        pairingCode: String,
        deviceId: LowercaseUUID,
        expiresAt: Date? = nil
    ) {
        self.version = version
        self.host = host
        self.port = port
        self.pairingCode = pairingCode
        self.deviceId = deviceId
        self.expiresAt = expiresAt
    }
}

public struct PairingRequest: Codable, Sendable, Equatable {
    public var pairingCode: String
    public var deviceId: LowercaseUUID
    public var deviceName: String
    public var platform: Platform
    public var appVersion: String

    public init(
        pairingCode: String,
        deviceId: LowercaseUUID,
        deviceName: String,
        platform: Platform,
        appVersion: String
    ) {
        self.pairingCode = pairingCode
        self.deviceId = deviceId
        self.deviceName = deviceName
        self.platform = platform
        self.appVersion = appVersion
    }
}

public struct PairingResponse: Codable, Sendable, Equatable {
    public var deviceToken: String
    public var peerDeviceId: LowercaseUUID
    public var peerDeviceName: String
    public var protocolVersion: Int
    public var wsUrl: String

    public init(
        deviceToken: String,
        peerDeviceId: LowercaseUUID,
        peerDeviceName: String,
        protocolVersion: Int = MacroidConstants.protocolVersion,
        wsUrl: String
    ) {
        self.deviceToken = deviceToken
        self.peerDeviceId = peerDeviceId
        self.peerDeviceName = peerDeviceName
        self.protocolVersion = protocolVersion
        self.wsUrl = wsUrl
    }
}

/// Fixed catalog. Unknown names are never executed.
public enum QuickAction: String, Codable, Sendable, CaseIterable, Equatable {
    case lockMac = "lock_mac"
    case pauseMedia = "pause_media"
    case openUrl = "open_url"
    case toggleMute = "toggle_mute"

    public var displayName: String {
        switch self {
        case .lockMac: return "Lock Mac"
        case .pauseMedia: return "Pause Media"
        case .openUrl: return "Open URL"
        case .toggleMute: return "Toggle Mute"
        }
    }
}

public struct ActionArgs: Codable, Sendable, Equatable {
    public var url: String?

    public init(url: String? = nil) {
        self.url = url
    }
}

public struct ActionInvoke: Codable, Sendable, Equatable {
    public var action: String
    public var args: ActionArgs?

    public init(action: String, args: ActionArgs? = nil) {
        self.action = action
        self.args = args
    }

    public init(action: QuickAction, args: ActionArgs? = nil) {
        self.action = action.rawValue
        self.args = args
    }

    public var catalogAction: QuickAction? {
        QuickAction(rawValue: action)
    }
}

public enum ActionResultStatus: String, Codable, Sendable, Equatable {
    case ok
    case denied
    case unsupported
    case invalidArgument = "invalid_argument"
    case failed
}

public struct ActionResult: Codable, Sendable, Equatable {
    public var messageId: LowercaseUUID
    public var action: String
    public var status: ActionResultStatus
    public var error: String?

    public init(
        messageId: LowercaseUUID,
        action: String,
        status: ActionResultStatus,
        error: String? = nil
    ) {
        self.messageId = messageId
        self.action = action
        self.status = status
        self.error = error
    }
}

/// Runtime URL gate for `open_url`. Schema checks are not sufficient on their own.
public enum ActionURL: Sendable {
    public static func isAllowed(_ raw: String) -> Bool {
        canonicalHTTPURL(raw) != nil
    }

    public static func canonicalHTTPURL(_ raw: String) -> URL? {
        guard raw == raw.trimmingCharacters(in: .whitespacesAndNewlines) else { return nil }
        guard !raw.isEmpty, raw.utf8.count <= MacroidConstants.maxOpenURLBytes else { return nil }
        if raw.unicodeScalars.contains(where: { CharacterSet.whitespacesAndNewlines.contains($0) || $0.value < 0x20 }) {
            return nil
        }
        let lowered = raw.lowercased()
        guard lowered.hasPrefix("http://") || lowered.hasPrefix("https://") else { return nil }
        guard let url = URL(string: raw), let scheme = url.scheme?.lowercased() else { return nil }
        guard scheme == "http" || scheme == "https" else { return nil }
        guard let host = url.host, !host.isEmpty else { return nil }
        return url
    }
}

public struct HealthResponse: Codable, Sendable, Equatable {
    public var status: String
    public var protocolVersion: Int
    public var appVersion: String?
    public var deviceId: LowercaseUUID?
    public var uptimeSeconds: Int?

    public init(
        status: String = "ok",
        protocolVersion: Int = MacroidConstants.protocolVersion,
        appVersion: String? = nil,
        deviceId: LowercaseUUID? = nil,
        uptimeSeconds: Int? = nil
    ) {
        self.status = status
        self.protocolVersion = protocolVersion
        self.appVersion = appVersion
        self.deviceId = deviceId
        self.uptimeSeconds = uptimeSeconds
    }
}

public struct NotificationAction: Codable, Sendable, Equatable {
    public var id: String
    public var title: String

    public init(id: String, title: String) {
        self.id = id
        self.title = title
    }
}

public struct NotificationPost: Codable, Sendable, Equatable {
    public var key: String
    public var packageName: String
    public var appName: String
    public var title: String
    public var text: String
    public var redacted: Bool
    public var actions: [NotificationAction]
    public var postedAt: Date?

    public init(
        key: String,
        packageName: String,
        appName: String,
        title: String,
        text: String,
        redacted: Bool,
        actions: [NotificationAction] = [],
        postedAt: Date? = nil
    ) {
        self.key = key
        self.packageName = packageName
        self.appName = appName
        self.title = title
        self.text = text
        self.redacted = redacted
        self.actions = actions
        self.postedAt = postedAt
    }
}

public struct NotificationDismiss: Codable, Sendable, Equatable {
    public var key: String

    public init(key: String) {
        self.key = key
    }
}

public struct NotificationActionInvoke: Codable, Sendable, Equatable {
    public var key: String
    public var actionId: String
    public var replyText: String?

    public init(key: String, actionId: String, replyText: String? = nil) {
        self.key = key
        self.actionId = actionId
        self.replyText = replyText
    }
}
