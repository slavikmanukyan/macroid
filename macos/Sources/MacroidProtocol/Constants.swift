import Foundation

/// Wire-protocol constants. Keep in lockstep with `protocol/constants.json`.
public enum MacroidConstants: Sendable {
    public static let protocolVersion = 1
    public static let defaultPort = 17_490
    public static let maxClipboardBytes = 1_048_576
    public static let maxClipboardHtmlBytes = 1_048_576
    public static let maxClipboardImageBytes = 8_388_608
    public static let maxClipboardImageDimension = 4_096
    public static let maxImageChunkBytes = 524_288
    public static let maxNotificationTextChars = 4_096
    public static let maxNotificationActions = 8
    public static let redactedNotificationText = "Notification content hidden"
    public static let maxFrameBytes = 2_621_440
    public static let maxFileDropBytes = 268_435_456
    public static let fileDropChunkBytes = 262_144
    public static let maxFileDropChunkBytes = 524_288
    public static let heartbeatIntervalSeconds: TimeInterval = 15
    public static let heartbeatTimeoutSeconds: TimeInterval = 45
    public static let pairingCodeDigits = 6
    public static let pairingTTLSeconds: TimeInterval = 300
    public static let pairingMaxAttempts = 5
    public static let wsPath = "/v1/ws"
    public static let healthPath = "/v1/health"
    public static let pairPath = "/v1/pair"
    public static let capabilitiesPath = "/v1/capabilities"
    public static let tokenPrefix = "macroid_"
    public static let cgnatPrefix = "100.64.0.0/10"
    public static let tailscaleIPv6Prefix = "fd7a:115c:a1e0::/48"
    public static let maxOpenURLBytes = 2_048
    public static let quickActionCapability = "action.invoke"
    public static let maxJSONDepth = 32
    public static let maxConcurrentConnections = 32
    public static let staleFileDropTempAgeSeconds: TimeInterval = 86_400
    public static let screenViewCapability = "screen.view"
    public static let maxScreenFrameBytes = 1_572_864
    public static let maxScreenDimension = 1_920
    public static let minScreenDimension = 320
    public static let defaultScreenMaxWidth = 1_280
    public static let defaultScreenMaxHeight = 1_280
    public static let defaultScreenFps = 3
    public static let maxScreenFps = 8
    public static let defaultScreenJpegQuality = 55
    public static let terminalShellCapability = "terminal.shell"
    public static let maxTerminalCommandChars = 4_096
    public static let maxTerminalOutputChunkChars = 8_192
    public static let maxTerminalOutputBytes = 524_288
    public static let screenControlCapability = "screen.control"
    public static let maxScreenKeyChars = 32
    public static let maxScreenKeyTextChars = 256
    public static let maxScreenPointerScrollDelta = 100.0
}
