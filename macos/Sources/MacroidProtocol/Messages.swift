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
        public var maxClipboardHtmlBytes: Int?
        public var maxClipboardImageBytes: Int?
        public var maxClipboardImageDimension: Int?
        public var maxFileDropBytes: Int?

        public init(
            maxClipboardBytes: Int = MacroidConstants.maxClipboardBytes,
            maxClipboardHtmlBytes: Int? = MacroidConstants.maxClipboardHtmlBytes,
            maxClipboardImageBytes: Int? = MacroidConstants.maxClipboardImageBytes,
            maxClipboardImageDimension: Int? = MacroidConstants.maxClipboardImageDimension,
            maxFileDropBytes: Int? = MacroidConstants.maxFileDropBytes
        ) {
            self.maxClipboardBytes = maxClipboardBytes
            self.maxClipboardHtmlBytes = maxClipboardHtmlBytes
            self.maxClipboardImageBytes = maxClipboardImageBytes
            self.maxClipboardImageDimension = maxClipboardImageDimension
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
        "file.browse",
        "file.manage",
        "notification.mirror",
        "screen.control",
        "screen.view",
        "terminal.shell"
    ]

    public static let v11Capabilities = [
        "action.invoke",
        "clipboard.html",
        "clipboard.image",
        "clipboard.request",
        "clipboard.sensitive",
        "clipboard.text",
        "file.drop",
        "file.browse",
        "file.manage",
        "notification.mirror",
        "screen.control",
        "screen.view",
        "terminal.shell"
    ]

    public static let notificationMirror = "notification.mirror"
    public static let screenView = "screen.view"
    public static let screenControl = "screen.control"
    public static let terminalShell = "terminal.shell"
    public static let fileBrowse = "file.browse"
    public static let fileManage = "file.manage"
}

public struct ClipboardUpdate: Codable, Sendable, Equatable {
    public var mimeType: String
    public var text: String
    public var sha256: String
    public var byteLength: Int
    public var originApp: String?
    public var sensitive: Bool?
    public var html: String?
    public var htmlSha256: String?
    public var htmlByteLength: Int?
    public var rtf: String?
    public var rtfSha256: String?
    public var rtfByteLength: Int?

    public init(
        mimeType: String = "text/plain",
        text: String,
        sha256: String,
        byteLength: Int,
        originApp: String? = nil,
        sensitive: Bool? = nil,
        html: String? = nil,
        htmlSha256: String? = nil,
        htmlByteLength: Int? = nil,
        rtf: String? = nil,
        rtfSha256: String? = nil,
        rtfByteLength: Int? = nil
    ) {
        self.mimeType = mimeType
        self.text = text
        self.sha256 = sha256
        self.byteLength = byteLength
        self.originApp = originApp
        self.sensitive = sensitive
        self.html = html
        self.htmlSha256 = htmlSha256
        self.htmlByteLength = htmlByteLength
        self.rtf = rtf
        self.rtfSha256 = rtfSha256
        self.rtfByteLength = rtfByteLength
    }

    /// Build an update from UTF-8 text, filling `sha256` and `byteLength`.
    public static func utf8Text(
        _ text: String,
        originApp: String? = nil,
        sensitive: Bool? = nil,
        html: String? = nil,
        rtf: String? = nil
    ) throws -> ClipboardUpdate {
        let snapshot = ClipboardDigest.snapshot(of: text)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        var update = ClipboardUpdate(
            text: text,
            sha256: snapshot.sha256,
            byteLength: snapshot.byteLength,
            originApp: originApp,
            sensitive: sensitive
        )
        if let html {
            try update.attachHTML(html)
        }
        if let rtf {
            try update.attachRTF(rtf)
        }
        update.trimRichTextToFrameBudget()
        return update
    }

    /// Drop RTF, then HTML, until `text` + rich representations fit in one frame.
    public mutating func trimRichTextToFrameBudget(
        maxFrameBytes: Int = MacroidConstants.maxFrameBytes
    ) {
        let budget = max(0, maxFrameBytes - 8_192)
        func combined() -> Int {
            byteLength + (htmlByteLength ?? 0) + (rtfByteLength ?? 0)
        }
        if combined() > budget {
            rtf = nil
            rtfSha256 = nil
            rtfByteLength = nil
        }
        if combined() > budget {
            html = nil
            htmlSha256 = nil
            htmlByteLength = nil
        }
    }

    public mutating func attachHTML(_ html: String) throws {
        let snapshot = ClipboardDigest.snapshot(of: html)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardHtmlBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        self.html = html
        self.htmlSha256 = snapshot.sha256
        self.htmlByteLength = snapshot.byteLength
    }

    public mutating func attachRTF(_ rtf: String) throws {
        let snapshot = ClipboardDigest.snapshot(of: rtf)
        guard snapshot.byteLength <= MacroidConstants.maxClipboardHtmlBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        self.rtf = rtf
        self.rtfSha256 = snapshot.sha256
        self.rtfByteLength = snapshot.byteLength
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
        try validateRichText(label: html, sha256: htmlSha256, byteLength: htmlByteLength)
        try validateRichText(label: rtf, sha256: rtfSha256, byteLength: rtfByteLength)
        let combined = byteLength + (htmlByteLength ?? 0) + (rtfByteLength ?? 0)
        guard combined <= MacroidConstants.maxFrameBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
    }

    private func validateRichText(label: String?, sha256: String?, byteLength: Int?) throws {
        if label == nil && sha256 == nil && byteLength == nil {
            return
        }
        guard let label, let sha256, let byteLength else {
            throw MacroidProtocolError.hashMismatch
        }
        let snapshot = ClipboardDigest.snapshot(of: label)
        guard snapshot.byteLength == byteLength else {
            throw MacroidProtocolError.byteLengthMismatch
        }
        guard snapshot.sha256 == sha256 else {
            throw MacroidProtocolError.hashMismatch
        }
        guard snapshot.byteLength <= MacroidConstants.maxClipboardHtmlBytes else {
            throw MacroidProtocolError.payloadTooLarge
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

public struct ClipboardImage: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var mimeType: String
    public var width: Int
    public var height: Int
    public var sha256: String
    public var byteLength: Int
    public var chunkIndex: Int
    public var chunkCount: Int
    public var chunkSha256: String
    public var chunkByteLength: Int
    public var data: String
    public var originApp: String?
    public var sensitive: Bool?

    public init(
        transferId: LowercaseUUID,
        mimeType: String,
        width: Int,
        height: Int,
        sha256: String,
        byteLength: Int,
        chunkIndex: Int,
        chunkCount: Int,
        chunkSha256: String,
        chunkByteLength: Int,
        data: String,
        originApp: String? = nil,
        sensitive: Bool? = nil
    ) {
        self.transferId = transferId
        self.mimeType = mimeType
        self.width = width
        self.height = height
        self.sha256 = sha256
        self.byteLength = byteLength
        self.chunkIndex = chunkIndex
        self.chunkCount = chunkCount
        self.chunkSha256 = chunkSha256
        self.chunkByteLength = chunkByteLength
        self.data = data
        self.originApp = originApp
        self.sensitive = sensitive
    }

    public func decodedChunk() throws -> Data {
        guard let decoded = Data(base64Encoded: data) else {
            throw MacroidProtocolError.hashMismatch
        }
        return decoded
    }

    public func validateChunkInvariants() throws {
        guard mimeType == "image/png" || mimeType == "image/jpeg" else {
            throw MacroidProtocolError.unsupportedMime(mimeType)
        }
        guard width >= 1, height >= 1,
              width <= MacroidConstants.maxClipboardImageDimension,
              height <= MacroidConstants.maxClipboardImageDimension else {
            throw MacroidProtocolError.payloadTooLarge
        }
        guard byteLength >= 1, byteLength <= MacroidConstants.maxClipboardImageBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        let decoded = try decodedChunk()
        guard decoded.count == chunkByteLength else {
            throw MacroidProtocolError.byteLengthMismatch
        }
        guard ClipboardDigest.sha256(of: decoded) == chunkSha256 else {
            throw MacroidProtocolError.hashMismatch
        }
        guard chunkByteLength >= 1, chunkByteLength <= MacroidConstants.maxImageChunkBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        guard chunkCount >= 1, chunkCount <= 16, chunkIndex >= 0, chunkIndex < chunkCount else {
            throw MacroidProtocolError.byteLengthMismatch
        }
        if chunkCount == 1 {
            guard sha256 == chunkSha256, byteLength == chunkByteLength else {
                throw MacroidProtocolError.hashMismatch
            }
        }
    }
}

public struct ClipboardImageCancel: Codable, Sendable, Equatable {
    public var transferId: LowercaseUUID
    public var reason: String?

    public init(transferId: LowercaseUUID, reason: String? = nil) {
        self.transferId = transferId
        self.reason = reason
    }
}

/// Capability intersection helpers for v1.1 media tokens.
public enum ClipboardCapabilities: Sendable {
    public static func imageEnabled(local: [String], peer: [String]) -> Bool {
        local.contains("clipboard.image") && peer.contains("clipboard.image")
    }

    public static func htmlEnabled(local: [String], peer: [String]) -> Bool {
        local.contains("clipboard.html") && peer.contains("clipboard.html")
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

public struct ScreenStart: Codable, Sendable, Equatable {
    public var maxWidth: Int?
    public var maxHeight: Int?
    public var maxFps: Int?
    public var quality: Int?

    public init(maxWidth: Int? = nil, maxHeight: Int? = nil, maxFps: Int? = nil, quality: Int? = nil) {
        self.maxWidth = maxWidth
        self.maxHeight = maxHeight
        self.maxFps = maxFps
        self.quality = quality
    }

    public var resolvedMaxWidth: Int {
        Self.clampDimension(maxWidth, fallback: MacroidConstants.defaultScreenMaxWidth)
    }

    public var resolvedMaxHeight: Int {
        Self.clampDimension(maxHeight, fallback: MacroidConstants.defaultScreenMaxHeight)
    }

    public var resolvedMaxFps: Int {
        min(MacroidConstants.maxScreenFps, max(1, maxFps ?? MacroidConstants.defaultScreenFps))
    }

    public var resolvedQuality: Int {
        min(80, max(20, quality ?? MacroidConstants.defaultScreenJpegQuality))
    }

    private static func clampDimension(_ value: Int?, fallback: Int) -> Int {
        min(MacroidConstants.maxScreenDimension, max(MacroidConstants.minScreenDimension, value ?? fallback))
    }
}

public struct ScreenStop: Codable, Sendable, Equatable {
    public init() {}
}

public enum ScreenStatusState: String, Codable, Sendable, Equatable {
    case streaming
    case stopped
    case permissionRequired = "permission_required"
    case unavailable
    case error
}

public struct ScreenStatus: Codable, Sendable, Equatable {
    public var state: ScreenStatusState
    public var width: Int?
    public var height: Int?
    public var reason: String?

    public init(state: ScreenStatusState, width: Int? = nil, height: Int? = nil, reason: String? = nil) {
        self.state = state
        self.width = width
        self.height = height
        self.reason = reason
    }
}

public struct ScreenFrame: Codable, Sendable, Equatable {
    public var frameId: LowercaseUUID
    public var mimeType: String
    public var width: Int
    public var height: Int
    public var sha256: String
    public var byteLength: Int
    public var data: String

    public init(
        frameId: LowercaseUUID = LowercaseUUID(),
        mimeType: String = "image/jpeg",
        width: Int,
        height: Int,
        sha256: String,
        byteLength: Int,
        data: String
    ) {
        self.frameId = frameId
        self.mimeType = mimeType
        self.width = width
        self.height = height
        self.sha256 = sha256
        self.byteLength = byteLength
        self.data = data
    }

    public static func jpeg(data jpeg: Data, width: Int, height: Int, frameId: LowercaseUUID = LowercaseUUID()) throws -> ScreenFrame {
        guard !jpeg.isEmpty, jpeg.count <= MacroidConstants.maxScreenFrameBytes else {
            throw MacroidProtocolError.payloadTooLarge
        }
        guard jpeg.starts(with: Data([0xFF, 0xD8, 0xFF])) else {
            throw MacroidProtocolError.unsupportedMime("image/jpeg")
        }
        return ScreenFrame(
            frameId: frameId,
            width: width,
            height: height,
            sha256: ClipboardDigest.sha256(of: jpeg),
            byteLength: jpeg.count,
            data: jpeg.base64EncodedString()
        )
    }

    public func decodedJPEG() throws -> Data {
        guard mimeType == "image/jpeg" else { throw MacroidProtocolError.unsupportedMime(mimeType) }
        guard let bytes = Data(base64Encoded: data) else { throw MacroidProtocolError.hashMismatch }
        guard bytes.count == byteLength else { throw MacroidProtocolError.byteLengthMismatch }
        guard ClipboardDigest.sha256(of: bytes) == sha256 else { throw MacroidProtocolError.hashMismatch }
        guard bytes.starts(with: Data([0xFF, 0xD8, 0xFF])) else { throw MacroidProtocolError.unsupportedMime(mimeType) }
        return bytes
    }
}

public struct TerminalRun: Codable, Sendable, Equatable {
    public var commandId: LowercaseUUID
    public var command: String

    public init(commandId: LowercaseUUID, command: String) {
        self.commandId = commandId
        self.command = command
    }

    public var sanitizedCommand: String? {
        let trimmed = command.trimmingCharacters(in: .whitespacesAndNewlines)
        guard !trimmed.isEmpty else { return nil }
        guard trimmed.count <= MacroidConstants.maxTerminalCommandChars else { return nil }
        guard !trimmed.contains("\0") else { return nil }
        return trimmed
    }
}

public struct TerminalStop: Codable, Sendable, Equatable {
    public var commandId: LowercaseUUID?

    public init(commandId: LowercaseUUID? = nil) {
        self.commandId = commandId
    }
}

public enum TerminalStream: String, Codable, Sendable, Equatable {
    case stdout
    case stderr
}

public struct TerminalOutput: Codable, Sendable, Equatable {
    public var commandId: LowercaseUUID
    public var stream: TerminalStream
    public var seq: Int
    public var text: String

    public init(commandId: LowercaseUUID, stream: TerminalStream, seq: Int, text: String) {
        self.commandId = commandId
        self.stream = stream
        self.seq = seq
        self.text = text
    }
}

public enum TerminalStatusState: String, Codable, Sendable, Equatable {
    case idle
    case running
    case finished
    case failed
    case stopped
    case permissionRequired = "permission_required"
    case unavailable
    case error
}

public struct TerminalStatus: Codable, Sendable, Equatable {
    public var commandId: LowercaseUUID?
    public var state: TerminalStatusState
    public var exitCode: Int?
    public var reason: String?
    public var cwd: String?

    public init(
        commandId: LowercaseUUID? = nil,
        state: TerminalStatusState,
        exitCode: Int? = nil,
        reason: String? = nil,
        cwd: String? = nil
    ) {
        self.commandId = commandId
        self.state = state
        self.exitCode = exitCode
        self.reason = reason
        self.cwd = cwd
    }
}

public struct ScreenControl: Codable, Sendable, Equatable {
    public var enabled: Bool

    public init(enabled: Bool) {
        self.enabled = enabled
    }
}

public enum ScreenControlStatusState: String, Codable, Sendable, Equatable {
    case ready
    case stopped
    case permissionRequired = "permission_required"
    case unavailable
    case error
}

public struct ScreenControlStatus: Codable, Sendable, Equatable {
    public var state: ScreenControlStatusState
    public var reason: String?

    public init(state: ScreenControlStatusState, reason: String? = nil) {
        self.state = state
        self.reason = reason
    }
}

public enum ScreenPointerAction: String, Codable, Sendable, Equatable {
    case move
    case down
    case up
    case click
    case scroll
}

public enum ScreenPointerButton: String, Codable, Sendable, Equatable {
    case left
    case right
    case middle
}

public struct ScreenPointer: Codable, Sendable, Equatable {
    public var action: ScreenPointerAction
    public var x: Double
    public var y: Double
    public var button: ScreenPointerButton?
    public var clickCount: Int?
    public var deltaX: Double?
    public var deltaY: Double?

    public init(
        action: ScreenPointerAction,
        x: Double,
        y: Double,
        button: ScreenPointerButton? = nil,
        clickCount: Int? = nil,
        deltaX: Double? = nil,
        deltaY: Double? = nil
    ) {
        self.action = action
        self.x = x
        self.y = y
        self.button = button
        self.clickCount = clickCount
        self.deltaX = deltaX
        self.deltaY = deltaY
    }

    public var resolvedButton: ScreenPointerButton { button ?? .left }

    public var resolvedClickCount: Int {
        min(3, max(1, clickCount ?? 1))
    }

    public var isValid: Bool {
        guard x.isFinite, y.isFinite, (0...1).contains(x), (0...1).contains(y) else { return false }
        if let clickCount, !(1...3).contains(clickCount) { return false }
        if let deltaX, !deltaX.isFinite || abs(deltaX) > MacroidConstants.maxScreenPointerScrollDelta { return false }
        if let deltaY, !deltaY.isFinite || abs(deltaY) > MacroidConstants.maxScreenPointerScrollDelta { return false }
        return true
    }
}

public enum ScreenKeyAction: String, Codable, Sendable, Equatable {
    case down
    case up
    case press
}

public enum ScreenKeyModifier: String, Codable, Sendable, Equatable {
    case shift
    case control
    case option
    case command
}

public struct ScreenKey: Codable, Sendable, Equatable {
    public var action: ScreenKeyAction
    public var key: String?
    public var text: String?
    public var modifiers: [ScreenKeyModifier]?

    public init(
        action: ScreenKeyAction,
        key: String? = nil,
        text: String? = nil,
        modifiers: [ScreenKeyModifier]? = nil
    ) {
        self.action = action
        self.key = key
        self.text = text
        self.modifiers = modifiers
    }

    public var isValid: Bool {
        let hasKey = !(key ?? "").isEmpty
        let hasText = !(text ?? "").isEmpty
        guard hasKey || hasText else { return false }
        if let key, key.count > MacroidConstants.maxScreenKeyChars || key.contains("\0") {
            return false
        }
        if let text, text.count > MacroidConstants.maxScreenKeyTextChars || text.contains("\0") {
            return false
        }
        if let modifiers {
            guard modifiers.count <= 4, Set(modifiers).count == modifiers.count else { return false }
        }
        return true
    }
}
