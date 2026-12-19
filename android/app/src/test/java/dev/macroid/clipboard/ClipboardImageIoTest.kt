package dev.macroid.clipboard

import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ClipboardImageIoTest {
    @Test
    fun runReadExecutesOffTheCallerThread() = runBlocking {
        val caller = Thread.currentThread()
        val worker = AtomicReference<Thread>()
        val result = ClipboardImageIo.runRead {
            worker.set(Thread.currentThread())
            "decoded"
        }
        assertEquals("decoded", result)
        assertNotEquals(caller, worker.get())
        assertTrue(worker.get().name.contains("DefaultDispatcher") || worker.get() != caller)
    }

    @Test
    fun runReadTimesOutWithoutBlockingTheCallerIndefinitely() = runBlocking {
        val started = System.nanoTime()
        val result = ClipboardImageIo.runRead(timeoutMs = 80L) {
            Thread.sleep(2_000)
            "late"
        }
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertNull(result)
        assertTrue("timeout should return well before the sleep finishes, elapsed=${elapsedMs}ms", elapsedMs < 1_500)
    }

    @Test
    fun runReadRethrowsCancellation() = runBlocking {
        val entered = CountDownLatch(1)
        val thrown = CompletableDeferred<Throwable?>()
        val job = launch(Dispatchers.Default) {
            try {
                ClipboardImageIo.runRead {
                    entered.countDown()
                    Thread.sleep(5_000)
                    "late"
                }
                thrown.complete(null)
            } catch (error: CancellationException) {
                thrown.complete(error)
                throw error
            }
        }
        assertTrue(entered.await(2, TimeUnit.SECONDS))
        job.cancel()
        val error = thrown.await()
        assertTrue(error is CancellationException)
        if (error !is CancellationException) {
            fail("expected CancellationException")
        }
    }

    @Test
    fun sourceCapsMatchDocumentedGuards() {
        assertEquals(32 * 1024 * 1024, AndroidClipboardAccess.MAX_SOURCE_BYTES)
        assertEquals(16_384, AndroidClipboardAccess.MAX_SOURCE_DIMENSION)
        assertTrue(ClipboardImageIo.sourceWithinCaps(AndroidClipboardAccess.MAX_SOURCE_BYTES, 16_384, 16_384))
        assertFalse(ClipboardImageIo.sourceWithinCaps(AndroidClipboardAccess.MAX_SOURCE_BYTES + 1, 1, 1))
        assertFalse(ClipboardImageIo.sourceWithinCaps(16, 16_385, 10))
        assertFalse(ClipboardImageIo.sourceWithinCaps(16, 10, 16_385))
        assertFalse(ClipboardImageIo.sourceWithinCaps(16, 0, 10))
    }
}
