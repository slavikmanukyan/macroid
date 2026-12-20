import Foundation
import MacroidProtocol

/// High-level host state shown in the menu bar popover.
enum SyncStatus: String, Equatable, Sendable, CaseIterable {
    case connected
    case waiting
    case paused
    case tailscaleOffline

    var title: String {
        switch self {
        case .connected: return "Connected"
        case .waiting: return "Waiting"
        case .paused: return "Paused"
        case .tailscaleOffline: return "Tailscale Offline"
        }
    }

    var detail: String {
        switch self {
        case .connected:
            return "Clipboard sync is active on the tailnet."
        case .waiting:
            return "Tailscale is up. Pair a phone to start syncing."
        case .paused:
            return "Auto-sync is off. You can still push the clipboard."
        case .tailscaleOffline:
            return "Tailscale is unreachable. Connect this Mac to the tailnet."
        }
    }

    /// Incoming-arrow symbol shown while a file-drop offer is waiting for confirmation.
    static let pendingFileDropMenuBarSymbol = "arrow.down.circle.fill"

    var menuBarSymbol: String {
        switch self {
        case .connected: return "rectangle.on.rectangle.fill"
        case .waiting: return "rectangle.on.rectangle"
        case .paused: return "pause.rectangle"
        case .tailscaleOffline: return "wifi.slash"
        }
    }

    func menuBarSymbol(pendingFileDrop: Bool) -> String {
        pendingFileDrop ? Self.pendingFileDropMenuBarSymbol : menuBarSymbol
    }

    var badgeSymbol: String {
        switch self {
        case .connected: return "checkmark.circle.fill"
        case .waiting: return "clock.fill"
        case .paused: return "pause.circle.fill"
        case .tailscaleOffline: return "exclamationmark.triangle.fill"
        }
    }

    /// Derive UI state from Tailscale reachability, the auto-sync toggle, and pairing.
    static func derive(
        tailscaleOnline: Bool,
        autoSync: Bool,
        hasPairedPeer: Bool,
        peerSessionActive: Bool
    ) -> SyncStatus {
        if !tailscaleOnline {
            return .tailscaleOffline
        }
        if !autoSync {
            return .paused
        }
        if hasPairedPeer && peerSessionActive {
            return .connected
        }
        return .waiting
    }
}

/// A phone (or other client) this Mac has issued a device token to.
struct PairedPeer: Identifiable, Hashable, Codable, Sendable {
    var id: String
    var deviceName: String
    var magicDNS: String?
    var pairedAt: Date

    var displayHost: String {
        if let magicDNS, !magicDNS.isEmpty {
            return magicDNS
        }
        return "MagicDNS pending"
    }
}

/// In-memory clipboard history row. Bodies stay in RAM only.
struct ClipboardHistoryEntry: Identifiable, Equatable, Sendable {
    let id: UUID
    let text: String
    let sha256: String
    let byteLength: Int
    let recordedAt: Date
    let originApp: String?
    let direction: Direction
    var kind: Kind

    enum Direction: String, Sendable {
        case local
        case remote
        case manualPush
    }

    init(
        id: UUID,
        text: String,
        sha256: String,
        byteLength: Int,
        recordedAt: Date,
        originApp: String?,
        direction: Direction,
        kind: Kind = .text
    ) {
        self.id = id
        self.text = text
        self.sha256 = sha256
        self.byteLength = byteLength
        self.recordedAt = recordedAt
        self.originApp = originApp
        self.direction = direction
        self.kind = kind
    }

    enum Kind: String, Sendable {
        case text
        case image
    }

    var preview: String {
        if kind == .image {
            return "Image · \(TransferFormatting.fileSize(byteLength))"
        }
        let collapsed = text
            .replacingOccurrences(of: "\n", with: " ")
            .trimmingCharacters(in: .whitespacesAndNewlines)
        if collapsed.isEmpty {
            return "(empty clipboard)"
        }
        if collapsed.count <= 80 {
            return collapsed
        }
        return String(collapsed.prefix(77)) + "…"
    }
}

/// User-facing preferences persisted locally (never tokens).
struct AppSettings: Equatable, Sendable {
    var autoSync: Bool
    var serverPort: Int
    var launchAtLogin: Bool
    var showMirroredNotifications: Bool
    var syncMedia: Bool
    var maxImageBytes: Int
    var maxImageDimension: Int
    /// Catalog action names the user has granted. Empty means default-deny.
    var allowedActions: [String]
    /// Host opt-in for the paired phone to view this Mac. Off until the user enables it.
    var allowScreenView: Bool
    /// Phone terminal stays denied until the user enables it.
    var allowPhoneTerminal: Bool
    /// Pointer and keyboard control stays denied until the user enables it.
    var allowScreenControl: Bool

    static let `default` = AppSettings(
        autoSync: true,
        serverPort: MacroidConstants.defaultPort,
        launchAtLogin: false,
        showMirroredNotifications: true,
        syncMedia: true,
        maxImageBytes: MacroidConstants.maxClipboardImageBytes,
        maxImageDimension: MacroidConstants.maxClipboardImageDimension,
        allowedActions: [],
        allowScreenView: false,
        allowPhoneTerminal: false,
        allowScreenControl: false
    )

    static func sanitizedImageBytes(_ value: Int) -> Int {
        min(max(value, 65_536), MacroidConstants.maxClipboardImageBytes)
    }

    static func sanitizedImageDimension(_ value: Int) -> Int {
        min(max(value, 64), MacroidConstants.maxClipboardImageDimension)
    }

    static func sanitizedPort(_ port: Int) -> Int {
        (1...65_535).contains(port) ? port : MacroidConstants.defaultPort
    }
}

/// Live pairing material shown in the pairing window.
struct PairingSession: Equatable, Sendable {
    var code: String
    var host: String
    var port: Int
    var deviceId: LowercaseUUID
    var deviceName: String
    var expiresAt: Date
    var uri: String

    var hostIsMagicDNS: Bool {
        TailscaleHost.isMagicDNS(host)
    }

    func remainingSeconds(at now: Date = Date()) -> Int {
        max(0, Int(expiresAt.timeIntervalSince(now).rounded(.down)))
    }

    func isExpired(at now: Date = Date()) -> Bool {
        now >= expiresAt
    }
}
