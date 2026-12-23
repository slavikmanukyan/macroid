import Foundation

/// v1 envelope `type` values. Unknown future types are represented by `custom`.
public enum MessageType: Hashable, Sendable, Codable {
    case deviceHello
    case clipboardUpdate
    case clipboardAck
    case clipboardRequest
    case clipboardImage
    case clipboardImageCancel
    case notificationPost
    case notificationDismiss
    case notificationAction
    case actionInvoke
    case actionResult
    case ping
    case pong
    case fileDropOffer
    case fileDropAccept
    case fileDropChunk
    case fileDropComplete
    case fileDropCancel
    case screenStart
    case screenStop
    case screenStatus
    case screenFrame
    case terminalRun
    case terminalStop
    case terminalOutput
    case terminalStatus
    case screenControl
    case screenControlStatus
    case screenPointer
    case screenKey
    case fileDropAck
    case fileList
    case fileListResult
    case filePull
    case fileRename
    case fileDelete
    case fileMutateResult
    case custom(String)

    public var rawValue: String {
        switch self {
        case .deviceHello: return "device.hello"
        case .clipboardUpdate: return "clipboard.update"
        case .clipboardAck: return "clipboard.ack"
        case .clipboardRequest: return "clipboard.request"
        case .clipboardImage: return "clipboard.image"
        case .clipboardImageCancel: return "clipboard.image.cancel"
        case .notificationPost: return "notification.post"
        case .notificationDismiss: return "notification.dismiss"
        case .notificationAction: return "notification.action"
        case .actionInvoke: return "action.invoke"
        case .actionResult: return "action.result"
        case .ping: return "ping"
        case .pong: return "pong"
        case .fileDropOffer: return "file.drop.offer"
        case .fileDropAccept: return "file.drop.accept"
        case .fileDropChunk: return "file.drop.chunk"
        case .fileDropComplete: return "file.drop.complete"
        case .fileDropCancel: return "file.drop.cancel"
        case .screenStart: return "screen.start"
        case .screenStop: return "screen.stop"
        case .screenStatus: return "screen.status"
        case .screenFrame: return "screen.frame"
        case .terminalRun: return "terminal.run"
        case .terminalStop: return "terminal.stop"
        case .terminalOutput: return "terminal.output"
        case .terminalStatus: return "terminal.status"
        case .screenControl: return "screen.control"
        case .screenControlStatus: return "screen.control.status"
        case .screenPointer: return "screen.pointer"
        case .screenKey: return "screen.key"
        case .fileDropAck: return "file.drop.ack"
        case .fileList: return "file.list"
        case .fileListResult: return "file.list.result"
        case .filePull: return "file.pull"
        case .fileRename: return "file.rename"
        case .fileDelete: return "file.delete"
        case .fileMutateResult: return "file.mutate.result"
        case .custom(let value): return value
        }
    }

    public init(rawValue: String) {
        switch rawValue {
        case "device.hello": self = .deviceHello
        case "clipboard.update": self = .clipboardUpdate
        case "clipboard.ack": self = .clipboardAck
        case "clipboard.request": self = .clipboardRequest
        case "clipboard.image": self = .clipboardImage
        case "clipboard.image.cancel": self = .clipboardImageCancel
        case "notification.post": self = .notificationPost
        case "notification.dismiss": self = .notificationDismiss
        case "notification.action": self = .notificationAction
        case "action.invoke": self = .actionInvoke
        case "action.result": self = .actionResult
        case "ping": self = .ping
        case "pong": self = .pong
        case "file.drop.offer": self = .fileDropOffer
        case "file.drop.accept": self = .fileDropAccept
        case "file.drop.chunk": self = .fileDropChunk
        case "file.drop.complete": self = .fileDropComplete
        case "file.drop.cancel": self = .fileDropCancel
        case "screen.start": self = .screenStart
        case "screen.stop": self = .screenStop
        case "screen.status": self = .screenStatus
        case "screen.frame": self = .screenFrame
        case "terminal.run": self = .terminalRun
        case "terminal.stop": self = .terminalStop
        case "terminal.output": self = .terminalOutput
        case "terminal.status": self = .terminalStatus
        case "screen.control": self = .screenControl
        case "screen.control.status": self = .screenControlStatus
        case "screen.pointer": self = .screenPointer
        case "screen.key": self = .screenKey
        case "file.drop.ack": self = .fileDropAck
        case "file.list": self = .fileList
        case "file.list.result": self = .fileListResult
        case "file.pull": self = .filePull
        case "file.rename": self = .fileRename
        case "file.delete": self = .fileDelete
        case "file.mutate.result": self = .fileMutateResult
        default: self = .custom(rawValue)
        }
    }

    public init(from decoder: Decoder) throws {
        let container = try decoder.singleValueContainer()
        self.init(rawValue: try container.decode(String.self))
    }

    public func encode(to encoder: Encoder) throws {
        var container = encoder.singleValueContainer()
        try container.encode(rawValue)
    }
}
