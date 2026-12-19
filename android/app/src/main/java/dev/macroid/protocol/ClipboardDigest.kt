package dev.macroid.protocol

import java.security.MessageDigest
import java.nio.charset.StandardCharsets

data class ClipboardSnapshot(
    val text: String,
    val sha256: String,
    val byteLength: Int
)

/** SHA-256 over UTF-8 bytes — the v1 identity of a clipboard snapshot. */
object ClipboardDigest {
    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun sha256(text: String): String = sha256(text.toByteArray(StandardCharsets.UTF_8))

    fun snapshot(text: String): ClipboardSnapshot {
        val bytes = text.toByteArray(StandardCharsets.UTF_8)
        return ClipboardSnapshot(text = text, sha256 = sha256(bytes), byteLength = bytes.size)
    }

    fun matches(update: ClipboardUpdate): Boolean {
        val expected = snapshot(update.text)
        return expected.sha256 == update.sha256 && expected.byteLength == update.byteLength
    }
}
