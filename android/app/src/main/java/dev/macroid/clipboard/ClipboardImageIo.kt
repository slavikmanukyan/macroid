package dev.macroid.clipboard

import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeout

/**
 * Off-main clipboard image I/O. Decode work runs on [Dispatchers.IO] with a
 * bounded timeout. [CancellationException] is rethrown; a timeout returns null
 * so callers can skip a stuck content-provider read without crashing.
 *
 * The timeout bounds the suspend caller even when the underlying stream read
 * is blocking and cannot be interrupted.
 */
object ClipboardImageIo {
    const val READ_TIMEOUT_MS = 8_000L

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun <T> runRead(
        timeoutMs: Long = READ_TIMEOUT_MS,
        dispatcher: CoroutineDispatcher = Dispatchers.IO,
        block: () -> T,
    ): T? {
        val scope = if (dispatcher === Dispatchers.IO) {
            ioScope
        } else {
            CoroutineScope(SupervisorJob() + dispatcher)
        }
        val work = scope.async { block() }
        return try {
            withTimeout(timeoutMs) { work.await() }
        } catch (_: TimeoutCancellationException) {
            work.cancel()
            null
        } catch (error: CancellationException) {
            work.cancel()
            throw error
        } catch (_: Exception) {
            null
        }
    }

    fun sourceWithinCaps(byteCount: Int, width: Int, height: Int): Boolean {
        if (byteCount < 0 || byteCount > AndroidClipboardAccess.MAX_SOURCE_BYTES) return false
        if (width <= 0 || height <= 0) return false
        if (width > AndroidClipboardAccess.MAX_SOURCE_DIMENSION) return false
        if (height > AndroidClipboardAccess.MAX_SOURCE_DIMENSION) return false
        return true
    }
}
