package dev.macroid.filedrop

import dev.macroid.protocol.FILE_DROP_CHUNK_BYTES
import dev.macroid.protocol.FileDropComplete
import dev.macroid.protocol.FileDropError
import dev.macroid.protocol.FileDropException
import dev.macroid.protocol.FileDropOffer
import dev.macroid.protocol.FileNameSanitizer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

class FileDropEngineTest {
    private lateinit var root: File
    private lateinit var downloads: File
    private lateinit var temp: File
    private lateinit var sender: FileDropEngine
    private lateinit var receiver: FileDropEngine

    @Before
    fun setUp() {
        root = Files.createTempDirectory("macroid-filedrop").toFile()
        downloads = File(root, "Downloads").also { it.mkdirs() }
        temp = File(root, "tmp").also { it.mkdirs() }
        val storage = FileDropStorage(downloads, temp)
        sender = FileDropEngine(storage)
        receiver = FileDropEngine(storage)
    }

    @After
    fun tearDown() {
        root.deleteRecursively()
    }

    @Test
    fun sanitizeRejectsTraversalAndControlCharacters() {
        assertEquals("hello.txt", FileNameSanitizer.sanitize("hello.txt"))
        assertEquals("hello.txt", FileNameSanitizer.sanitize("folder/hello.txt"))
        assertNull(FileNameSanitizer.sanitize("../secret.txt"))
        assertNull(FileNameSanitizer.sanitize("..\\secret.txt"))
        assertNull(FileNameSanitizer.sanitize("foo/../../etc/passwd"))
        assertNull(FileNameSanitizer.sanitize("hello\u0007.txt"))
        assertNull(FileNameSanitizer.sanitize("hello\u0000.txt"))
        assertNull(FileNameSanitizer.sanitize("CON"))
        assertNull(FileNameSanitizer.sanitize("nul.txt"))
        assertNull(FileNameSanitizer.sanitize("COM1.log"))
        assertNull(FileNameSanitizer.sanitize("LPT9"))
        assertNull(FileNameSanitizer.sanitize("."))
        assertNull(FileNameSanitizer.sanitize(".."))
        assertNull(FileNameSanitizer.sanitize(""))
        assertEquals("bashrc", FileNameSanitizer.sanitize(".bashrc"))
        assertEquals("DS_Store", FileNameSanitizer.sanitize(".DS_Store"))
        assertNull(FileNameSanitizer.sanitize("..."))
        assertEquals("a".repeat(255), FileNameSanitizer.sanitize("a".repeat(255)))
        assertNull(FileNameSanitizer.sanitize("a".repeat(256)))
        assertNull(FileNameSanitizer.sanitize("é".repeat(128)))
        assertEquals("é".repeat(127), FileNameSanitizer.sanitize("é".repeat(127)))
        val longExisting = "b".repeat(255)
        val collided = FileNameSanitizer.collisionSafeName(longExisting, setOf(longExisting))
        assertTrue(FileNameSanitizer.utf8ByteCount(collided) <= 255)
        assertTrue(collided != longExisting)
    }

    @Test
    fun offerAcceptChunkedTransferAndChecksum() {
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source, mimeType = "text/plain")
        assertEquals("hello.txt", offer.filename)
        assertEquals(5, offer.byteLength)
        assertEquals("2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824", offer.sha256)

        val pending = receiver.handleOffer(offer, "My Mac")
        assertEquals("hello.txt", pending.sanitizedFilename)
        assertEquals("My Mac", pending.senderName)

        val accept = receiver.acceptPending()
        assertTrue(accept.accepted)
        assertEquals(0, accept.resumeOffset)
        sender.handleAccept(accept)
        while (true) {
            val chunk = sender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        val saved = receiver.handleComplete(sender.completeMessage())
        assertEquals("hello.txt", saved.name)
        assertEquals("hello", saved.readText())
    }

    @Test
    fun declineDoesNotWriteFile() {
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        val decline = receiver.decline()
        assertFalse(decline.accepted)
        assertEquals("user_declined", decline.reason)
        try {
            sender.handleAccept(decline)
            throw AssertionError("expected cancel")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.CANCELLED, error.error)
        }
        assertTrue(downloads.list().isNullOrEmpty())
    }

    @Test
    fun invalidTransferIdIsRejected() {
        val offer = FileDropOffer(
            transferId = "../escape-id",
            filename = "hello.txt",
            byteLength = 5,
            sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        try {
            receiver.handleOffer(offer, "My Mac")
            throw AssertionError("expected unknown transfer")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.UNKNOWN_TRANSFER, error.error)
        }
        assertNull(receiver.pendingIncoming)
        assertTrue(temp.list().isNullOrEmpty())
    }

    @Test
    fun mismatchedCompleteTransferIdKeepsInbound() {
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        while (true) {
            val chunk = sender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        try {
            receiver.handleComplete(
                FileDropComplete("22222222-2222-4222-8222-222222222202", offer.sha256, offer.byteLength)
            )
            throw AssertionError("expected unknown transfer")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.UNKNOWN_TRANSFER, error.error)
        }
        assertEquals(offer.byteLength, receiver.inboundProgress?.bytesTransferred)
        assertTrue(temp.list()?.any { it.endsWith(".part") } == true)
        val saved = receiver.handleComplete(sender.completeMessage())
        assertEquals("hello", saved.readText())
    }

    @Test
    fun reconnectResumeReusesSameReceiverInstance() {
        val payload = ByteArray(FILE_DROP_CHUNK_BYTES + 16) { index -> (index % 251).toByte() }
        val source = writeSource("blob.bin", payload)
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        val first = sender.nextChunk()!!
        receiver.handleChunk(first)
        assertEquals(first.byteLength, receiver.inboundProgress?.bytesTransferred)

        receiver.pauseInboundOnDisconnect()
        assertNull(receiver.inboundProgress)
        assertTrue(temp.list()?.any { it.endsWith(".part") } == true)

        receiver.handleOffer(offer, "My Mac")
        val resumeAccept = receiver.acceptPending()
        assertEquals(first.byteLength, resumeAccept.resumeOffset)

        val resumedSender = FileDropEngine(FileDropStorage(downloads, temp))
        resumedSender.beginSend(source, transferId = offer.transferId)
        resumedSender.handleAccept(resumeAccept)
        while (true) {
            val chunk = resumedSender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        val saved = receiver.handleComplete(resumedSender.completeMessage())
        assertTrue(payload.contentEquals(saved.readBytes()))
    }

    @Test
    fun quotedFilenameRoundTripsThroughMetaJson() {
        val source = writeSource("say \"hi\".txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        assertEquals("say \"hi\".txt", offer.filename)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        val first = sender.nextChunk()!!
        receiver.handleChunk(first)

        receiver.pauseInboundOnDisconnect()
        receiver.handleOffer(offer, "My Mac")
        val resumeAccept = receiver.acceptPending()
        assertEquals(first.byteLength, resumeAccept.resumeOffset)
        sender.handleAccept(resumeAccept)
        while (true) {
            val chunk = sender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        val saved = receiver.handleComplete(sender.completeMessage())
        assertEquals("say \"hi\".txt", saved.name)
        assertEquals("hello", saved.readText())
    }

    @Test
    fun resumeOffsetContinuesPartialFile() {
        val payload = ByteArray(FILE_DROP_CHUNK_BYTES + 16) { index -> (index % 251).toByte() }
        val source = writeSource("blob.bin", payload)
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        val first = sender.nextChunk()!!
        receiver.handleChunk(first)
        assertEquals(first.byteLength, receiver.inboundProgress?.bytesTransferred)

        val resumed = FileDropEngine(FileDropStorage(downloads, temp))
        resumed.handleOffer(offer, "My Mac")
        val resumeAccept = resumed.acceptPending()
        assertEquals(first.byteLength, resumeAccept.resumeOffset)

        val resumedSender = FileDropEngine(FileDropStorage(downloads, temp))
        resumedSender.beginSend(source, transferId = offer.transferId)
        resumedSender.handleAccept(resumeAccept)
        while (true) {
            val chunk = resumedSender.nextChunk() ?: break
            resumed.handleChunk(chunk)
        }
        val saved = resumed.handleComplete(resumedSender.completeMessage())
        assertTrue(payload.contentEquals(saved.readBytes()))
    }

    @Test
    fun checksumMismatchRejectsAndCleansTemp() {
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        while (true) {
            val chunk = sender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        try {
            receiver.handleComplete(
                FileDropComplete(offer.transferId, "a".repeat(64), 5)
            )
            throw AssertionError("expected hash mismatch")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.HASH_MISMATCH, error.error)
        }
        assertTrue(downloads.list().isNullOrEmpty())
        assertTrue(temp.list()?.none { it.endsWith(".part") } != false)
    }

    @Test
    fun pathTraversalOfferIsRejected() {
        val offer = FileDropOffer(
            transferId = "11111111-1111-4111-8111-111111111101",
            filename = "../secret.txt",
            byteLength = 5,
            sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        try {
            receiver.handleOffer(offer, "My Mac")
            throw AssertionError("expected invalid filename")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.INVALID_FILENAME, error.error)
        }
        assertNull(receiver.pendingIncoming)
    }

    @Test
    fun cancellationCleansInboundTemp() {
        val source = writeSource("hello.txt", "hello world!!!!".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        sender.nextChunk()?.let { receiver.handleChunk(it) }
        val cancel = receiver.cancelInbound()!!
        assertEquals(offer.transferId, cancel.transferId)
        sender.handleCancel(cancel)
        assertNull(receiver.inboundProgress)
        assertTrue(downloads.list().isNullOrEmpty())
        assertTrue(temp.list()?.none { it.endsWith(".part") } != false)
    }

    @Test
    fun oversizedChunkIsRejected() {
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        val huge = ByteArray(dev.macroid.protocol.MAX_FILE_DROP_CHUNK_BYTES + 1) { 0x61 }
        val chunk = dev.macroid.protocol.FileDropChunk.make(offer.transferId, 0, 0, huge)
        try {
            receiver.handleChunk(chunk)
            throw AssertionError("expected invalid chunk")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.INVALID_CHUNK, error.error)
        }
    }

    @Test
    fun symlinkPartFileIsRejected() {
        val offer = FileDropOffer(
            transferId = "11111111-1111-4111-8111-111111111101",
            filename = "hello.txt",
            byteLength = 5,
            sha256 = "2cf24dba5fb0a30e26e83b2ac5b9e29e1b161e5c1fa7425e73043362938b9824"
        )
        receiver.handleOffer(offer, "My Mac")
        val outside = File(root, "outside.txt").also { it.writeText("secret") }
        val part = File(temp, "${offer.transferId}.part")
        Files.createSymbolicLink(part.toPath(), outside.toPath())
        try {
            receiver.acceptPending()
            throw AssertionError("expected symlink rejection")
        } catch (error: FileDropException) {
            assertEquals(FileDropError.IO_FAILURE, error.error)
        }
        assertEquals("secret", outside.readText())
    }

    @Test
    fun staleTempFilesAreRemoved() {
        val stale = File(temp, "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa.part")
        stale.writeText("old")
        stale.setLastModified(System.currentTimeMillis() - 90_000)
        receiver.cleanupStaleTemps(maxAgeMs = 60_000)
        assertFalse(stale.exists())
    }

    @Test
    fun collisionSafeSave() {
        File(downloads, "hello.txt").writeText("old")
        val source = writeSource("hello.txt", "hello".toByteArray())
        val offer = sender.beginSend(source)
        receiver.handleOffer(offer, "My Mac")
        sender.handleAccept(receiver.acceptPending())
        while (true) {
            val chunk = sender.nextChunk() ?: break
            receiver.handleChunk(chunk)
        }
        val saved = receiver.handleComplete(sender.completeMessage())
        assertEquals("hello (1).txt", saved.name)
    }

    private fun writeSource(name: String, bytes: ByteArray): File {
        val file = File(root, name)
        file.writeBytes(bytes)
        return file
    }
}
