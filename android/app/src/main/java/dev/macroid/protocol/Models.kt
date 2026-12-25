package dev.macroid.protocol

import kotlinx.serialization.Serializable

const val PROTOCOL_VERSION = 1
const val DEFAULT_PORT = 17_490
const val MAX_CLIPBOARD_BYTES = 1_048_576
const val MAX_CLIPBOARD_HTML_BYTES = 1_048_576
const val MAX_CLIPBOARD_IMAGE_BYTES = 8_388_608
const val MAX_CLIPBOARD_IMAGE_DIMENSION = 4_096
const val MAX_IMAGE_CHUNK_BYTES = 524_288
const val MAX_FRAME_BYTES = 2_621_440
const val MAX_FILE_DROP_BYTES = 268_435_456
const val FILE_DROP_CHUNK_BYTES = 262_144
const val MAX_FILE_DROP_CHUNK_BYTES = 524_288
const val MAX_SCREEN_FRAME_BYTES = 1_572_864
const val MAX_SCREEN_DIMENSION = 1_920
const val DEFAULT_SCREEN_MAX_WIDTH = 1_280
const val DEFAULT_SCREEN_MAX_HEIGHT = 1_280
const val DEFAULT_SCREEN_FPS = 3
const val MAX_SCREEN_FPS = 8
const val DEFAULT_SCREEN_JPEG_QUALITY = 55
const val MAX_TERMINAL_COMMAND_CHARS = 4_096
const val MAX_TERMINAL_OUTPUT_CHUNK_CHARS = 8_192
const val MAX_TERMINAL_OUTPUT_BYTES = 524_288
const val MAX_TERMINAL_UI_CHARS = 65_536
const val MAX_SCREEN_KEY_CHARS = 32
const val MAX_SCREEN_KEY_TEXT_CHARS = 256
const val MAX_SCREEN_POINTER_SCROLL_DELTA = 100.0
const val WS_PATH = "/v1/ws"
const val HEALTH_PATH = "/v1/health"
const val PAIR_PATH = "/v1/pair"
const val CAPABILITIES_PATH = "/v1/capabilities"

object MessageTypes {
    const val DEVICE_HELLO = "device.hello"
    const val CLIPBOARD_UPDATE = "clipboard.update"
    const val CLIPBOARD_ACK = "clipboard.ack"
    const val CLIPBOARD_REQUEST = "clipboard.request"
    const val CLIPBOARD_IMAGE = "clipboard.image"
    const val CLIPBOARD_IMAGE_CANCEL = "clipboard.image.cancel"
    const val NOTIFICATION_POST = "notification.post"
    const val NOTIFICATION_DISMISS = "notification.dismiss"
    const val NOTIFICATION_ACTION = "notification.action"
    const val ACTION_INVOKE = "action.invoke"
    const val ACTION_RESULT = "action.result"
    const val PING = "ping"
    const val PONG = "pong"
    const val FILE_DROP_OFFER = "file.drop.offer"
    const val FILE_DROP_ACCEPT = "file.drop.accept"
    const val FILE_DROP_CHUNK = "file.drop.chunk"
    const val FILE_DROP_COMPLETE = "file.drop.complete"
    const val FILE_DROP_CANCEL = "file.drop.cancel"
    const val SCREEN_START = "screen.start"
    const val SCREEN_STOP = "screen.stop"
    const val SCREEN_STATUS = "screen.status"
    const val SCREEN_FRAME = "screen.frame"
    const val TERMINAL_RUN = "terminal.run"
    const val TERMINAL_STOP = "terminal.stop"
    const val TERMINAL_OUTPUT = "terminal.output"
    const val TERMINAL_STATUS = "terminal.status"
    const val SCREEN_CONTROL = "screen.control"
    const val SCREEN_CONTROL_STATUS = "screen.control.status"
    const val SCREEN_POINTER = "screen.pointer"
    const val SCREEN_KEY = "screen.key"
    const val FILE_DROP_ACK = "file.drop.ack"
    const val FILE_LIST = "file.list"
    const val FILE_LIST_RESULT = "file.list.result"
    const val FILE_PULL = "file.pull"
    const val FILE_RENAME = "file.rename"
    const val FILE_DELETE = "file.delete"
    const val FILE_MUTATE_RESULT = "file.mutate.result"
}

object Capabilities {
    const val CLIPBOARD_TEXT = "clipboard.text"
    const val CLIPBOARD_REQUEST = "clipboard.request"
    const val CLIPBOARD_SENSITIVE = "clipboard.sensitive"
    const val NOTIFICATION_MIRROR = "notification.mirror"
    const val FILE_DROP = "file.drop"
    const val SCREEN_VIEW = "screen.view"
    const val TERMINAL_SHELL = "terminal.shell"
    const val SCREEN_CONTROL = "screen.control"
    const val FILE_BROWSE = "file.browse"
    const val FILE_MANAGE = "file.manage"
}

const val MAX_NOTIFICATION_TEXT_CHARS = 4096
const val MAX_NOTIFICATION_ACTIONS = 8
const val REDACTED_NOTIFICATION_TEXT = "Notification content hidden"

@Serializable
data class Envelope(
    val version: Int = PROTOCOL_VERSION,
    val id: String,
    val type: String,
    val timestamp: String,
    val sourceDeviceId: String,
    val payload: kotlinx.serialization.json.JsonObject
)

@Serializable
data class DeviceHello(
    val deviceId: String,
    val deviceName: String,
    val platform: String,
    val appVersion: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val capabilities: List<String>,
    val limits: Limits? = Limits()
) {
    @Serializable
    data class Limits(
        val maxClipboardBytes: Int = MAX_CLIPBOARD_BYTES,
        val maxClipboardHtmlBytes: Int? = MAX_CLIPBOARD_HTML_BYTES,
        val maxClipboardImageBytes: Int? = MAX_CLIPBOARD_IMAGE_BYTES,
        val maxClipboardImageDimension: Int? = MAX_CLIPBOARD_IMAGE_DIMENSION,
        val maxFileDropBytes: Int? = MAX_FILE_DROP_BYTES
    )

    companion object {
        val V1_CAPABILITIES = listOf(
            QuickActions.CAPABILITY,
            Capabilities.CLIPBOARD_REQUEST,
            Capabilities.CLIPBOARD_SENSITIVE,
            Capabilities.CLIPBOARD_TEXT,
            Capabilities.FILE_DROP,
            Capabilities.FILE_BROWSE,
            Capabilities.FILE_MANAGE,
            Capabilities.NOTIFICATION_MIRROR,
            Capabilities.SCREEN_CONTROL,
            Capabilities.SCREEN_VIEW,
            Capabilities.TERMINAL_SHELL
        )
        val V11_CAPABILITIES = listOf(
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
        )
    }
}

@Serializable
data class ClipboardUpdate(
    val mimeType: String = "text/plain",
    val text: String,
    val sha256: String,
    val byteLength: Int,
    val originApp: String? = null,
    val sensitive: Boolean? = null,
    val html: String? = null,
    val htmlSha256: String? = null,
    val htmlByteLength: Int? = null,
    val rtf: String? = null,
    val rtfSha256: String? = null,
    val rtfByteLength: Int? = null,
) {
    companion object {
        fun utf8Text(
            text: String,
            originApp: String? = null,
            sensitive: Boolean? = null,
            html: String? = null,
            rtf: String? = null,
        ): ClipboardUpdate {
            val snapshot = ClipboardDigest.snapshot(text)
            val htmlSnap = html?.let { ClipboardDigest.snapshot(it) }
            val rtfSnap = rtf?.let { ClipboardDigest.snapshot(it) }
            return ClipboardUpdate(
                text = snapshot.text,
                sha256 = snapshot.sha256,
                byteLength = snapshot.byteLength,
                originApp = originApp,
                sensitive = sensitive,
                html = html,
                htmlSha256 = htmlSnap?.sha256,
                htmlByteLength = htmlSnap?.byteLength,
                rtf = rtf,
                rtfSha256 = rtfSnap?.sha256,
                rtfByteLength = rtfSnap?.byteLength,
            ).trimmedToFrameBudget()
        }
    }

    /** Drop RTF, then HTML, until text + rich representations fit in one frame. */
    fun trimmedToFrameBudget(maxFrameBytes: Int = MAX_FRAME_BYTES): ClipboardUpdate {
        val budget = maxOf(0, maxFrameBytes - 8_192)
        fun combined(htmlBytes: Int?, rtfBytes: Int?) =
            byteLength + (htmlBytes ?: 0) + (rtfBytes ?: 0)
        var nextHtml = html
        var nextHtmlSha = htmlSha256
        var nextHtmlLen = htmlByteLength
        var nextRtf = rtf
        var nextRtfSha = rtfSha256
        var nextRtfLen = rtfByteLength
        if (combined(nextHtmlLen, nextRtfLen) > budget) {
            nextRtf = null
            nextRtfSha = null
            nextRtfLen = null
        }
        if (combined(nextHtmlLen, nextRtfLen) > budget) {
            nextHtml = null
            nextHtmlSha = null
            nextHtmlLen = null
        }
        return copy(
            html = nextHtml,
            htmlSha256 = nextHtmlSha,
            htmlByteLength = nextHtmlLen,
            rtf = nextRtf,
            rtfSha256 = nextRtfSha,
            rtfByteLength = nextRtfLen,
        )
    }
}

@Serializable
data class ClipboardImage(
    val transferId: String,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val sha256: String,
    val byteLength: Int,
    val chunkIndex: Int,
    val chunkCount: Int,
    val chunkSha256: String,
    val chunkByteLength: Int,
    val data: String,
    val originApp: String? = null,
    val sensitive: Boolean? = null,
)

@Serializable
data class ClipboardImageCancel(
    val transferId: String,
    val reason: String? = null,
)

object ClipboardCapabilities {
    fun imageEnabled(local: List<String>, peer: List<String>): Boolean =
        "clipboard.image" in local && "clipboard.image" in peer

    fun htmlEnabled(local: List<String>, peer: List<String>): Boolean =
        "clipboard.html" in local && "clipboard.html" in peer
}

@Serializable
data class ClipboardAck(
    val messageId: String,
    val status: String,
    val reason: String? = null
)

@Serializable
data class ClipboardRequest(
    val mimeTypes: List<String>? = listOf("text/plain")
)

@Serializable
data class Heartbeat(
    val nonce: String,
    val sentAt: String? = null
)

@Serializable
data class PairingQr(
    val version: Int = PROTOCOL_VERSION,
    val host: String,
    val port: Int = DEFAULT_PORT,
    val pairingCode: String,
    val deviceId: String,
    val expiresAt: String? = null
)

@Serializable
data class PairingRequest(
    val pairingCode: String,
    val deviceId: String,
    val deviceName: String,
    val platform: String = "android",
    val appVersion: String
)

@Serializable
data class PairingResponse(
    val deviceToken: String,
    val peerDeviceId: String,
    val peerDeviceName: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val wsUrl: String
)

object QuickActions {
    const val LOCK_MAC = "lock_mac"
    const val PAUSE_MEDIA = "pause_media"
    const val OPEN_URL = "open_url"
    const val TOGGLE_MUTE = "toggle_mute"
    const val CAPABILITY = "action.invoke"
    const val MAX_URL_BYTES = 2048

    val CATALOG = listOf(LOCK_MAC, PAUSE_MEDIA, OPEN_URL, TOGGLE_MUTE)

    fun isCatalogAction(action: String): Boolean = action in CATALOG
}

@Serializable
data class ActionArgs(
    val url: String? = null
)

@Serializable
data class ActionInvoke(
    val action: String,
    val args: ActionArgs? = null
)

@Serializable
data class ActionResult(
    val messageId: String,
    val action: String,
    val status: String,
    val error: String? = null
) {
    companion object {
        const val OK = "ok"
        const val DENIED = "denied"
        const val UNSUPPORTED = "unsupported"
        const val INVALID_ARGUMENT = "invalid_argument"
        const val FAILED = "failed"
    }
}

@Serializable
data class HealthResponse(
    val status: String,
    val protocolVersion: Int = PROTOCOL_VERSION,
    val appVersion: String? = null,
    val deviceId: String? = null,
    val uptimeSeconds: Int? = null
)

@Serializable
data class NotificationAction(
    val id: String,
    val title: String
)

@Serializable
data class NotificationPost(
    val key: String,
    val packageName: String,
    val appName: String,
    val title: String,
    val text: String,
    val redacted: Boolean,
    val actions: List<NotificationAction> = emptyList(),
    val postedAt: String? = null
)

@Serializable
data class NotificationDismiss(
    val key: String
)

@Serializable
data class NotificationActionInvoke(
    val key: String,
    val actionId: String,
    val replyText: String? = null
)

@Serializable
data class ScreenStart(
    val maxWidth: Int? = DEFAULT_SCREEN_MAX_WIDTH,
    val maxHeight: Int? = DEFAULT_SCREEN_MAX_HEIGHT,
    val maxFps: Int? = DEFAULT_SCREEN_FPS,
    val quality: Int? = DEFAULT_SCREEN_JPEG_QUALITY
)

@Serializable
class ScreenStop

@Serializable
data class ScreenStatus(
    val state: String,
    val width: Int? = null,
    val height: Int? = null,
    val reason: String? = null
) {
    companion object {
        const val STREAMING = "streaming"
        const val STOPPED = "stopped"
        const val PERMISSION_REQUIRED = "permission_required"
        const val UNAVAILABLE = "unavailable"
        const val ERROR = "error"
    }
}

@Serializable
data class ScreenFrame(
    val frameId: String,
    val mimeType: String = "image/jpeg",
    val width: Int,
    val height: Int,
    val sha256: String,
    val byteLength: Int,
    val data: String
)

@Serializable
data class TerminalRun(
    val commandId: String,
    val command: String
)

@Serializable
data class TerminalStop(
    val commandId: String? = null
)

@Serializable
data class TerminalOutput(
    val commandId: String,
    val stream: String,
    val seq: Int,
    val text: String
) {
    companion object {
        const val STDOUT = "stdout"
        const val STDERR = "stderr"
    }
}

@Serializable
data class TerminalStatus(
    val commandId: String? = null,
    val state: String,
    val exitCode: Int? = null,
    val reason: String? = null,
    val cwd: String? = null
) {
    companion object {
        const val RUNNING = "running"
        const val FINISHED = "finished"
        const val FAILED = "failed"
        const val STOPPED = "stopped"
        const val PERMISSION_REQUIRED = "permission_required"
        const val UNAVAILABLE = "unavailable"
        const val ERROR = "error"
        const val IDLE = "idle"
    }
}

@Serializable
data class ScreenControl(
    val enabled: Boolean
)

@Serializable
data class ScreenControlStatus(
    val state: String,
    val reason: String? = null
) {
    companion object {
        const val READY = "ready"
        const val STOPPED = "stopped"
        const val PERMISSION_REQUIRED = "permission_required"
        const val UNAVAILABLE = "unavailable"
        const val ERROR = "error"
    }
}

@Serializable
data class ScreenPointer(
    val action: String,
    val x: Double,
    val y: Double,
    val button: String? = null,
    val clickCount: Int? = null,
    val deltaX: Double? = null,
    val deltaY: Double? = null
) {
    companion object {
        const val MOVE = "move"
        const val DOWN = "down"
        const val UP = "up"
        const val CLICK = "click"
        const val SCROLL = "scroll"
        const val LEFT = "left"
        const val RIGHT = "right"
        const val MIDDLE = "middle"
    }
}

@Serializable
data class ScreenKey(
    val action: String,
    val key: String? = null,
    val text: String? = null,
    val modifiers: List<String>? = null
) {
    companion object {
        const val DOWN = "down"
        const val UP = "up"
        const val PRESS = "press"
        const val SHIFT = "shift"
        const val CONTROL = "control"
        const val OPTION = "option"
        const val COMMAND = "command"
    }
}
