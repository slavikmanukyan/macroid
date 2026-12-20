package dev.macroid.screen

import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.MAX_SCREEN_FRAME_BYTES
import dev.macroid.protocol.ScreenFrame
import java.util.Base64

object ScreenFrameDecoder {
    fun decode(frame: ScreenFrame): ByteArray? {
        if (frame.mimeType != "image/jpeg") return null
        if (frame.width !in 1..1920 || frame.height !in 1..1920) return null
        if (frame.byteLength !in 1..MAX_SCREEN_FRAME_BYTES) return null
        val bytes = try {
            Base64.getDecoder().decode(frame.data)
        } catch (_: IllegalArgumentException) {
            return null
        }
        if (bytes.size != frame.byteLength) return null
        if (ClipboardDigest.sha256(bytes) != frame.sha256) return null
        if (bytes.size < 3 || bytes[0] != 0xFF.toByte() || bytes[1] != 0xD8.toByte() || bytes[2] != 0xFF.toByte()) {
            return null
        }
        return bytes
    }
}
