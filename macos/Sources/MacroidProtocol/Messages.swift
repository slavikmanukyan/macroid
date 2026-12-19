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

        public init(maxClipboardBytes: Int = MacroidConstants.maxClipboardBytes) {
            self.maxClipboardBytes = maxClipboardBytes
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
        "clipboard.request",
        "clipboard.sensitive",
        "clipboard.text",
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
