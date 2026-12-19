package dev.macroid.shizuku

import dev.macroid.protocol.MAX_CLIPBOARD_BYTES

/**
 * Binder transactions share a 1 MiB buffer, and [android.os.Parcel.writeString]
 * encodes text as UTF-16. Guard the UserService → app callback so a large clip
 * cannot throw [android.os.TransactionTooLargeException].
 */
object BinderClipPayload {
    const val BINDER_BUFFER_BYTES = 1_048_576
    const val PARCEL_OVERHEAD_BYTES = 4_096

    fun utf16Bytes(text: String): Int = text.length * 2

    fun canParcel(text: String?, maxUtf8Bytes: Int = MAX_CLIPBOARD_BYTES): Boolean {
        if (text == null) return true
        if (text.toByteArray(Charsets.UTF_8).size > maxUtf8Bytes) return false
        val utf16 = utf16Bytes(text).toLong() + PARCEL_OVERHEAD_BYTES
        return utf16 < BINDER_BUFFER_BYTES
    }
}
