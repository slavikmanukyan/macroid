package dev.macroid.protocol

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class ClipboardImageChunksTest {
    private val png = Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAACklEQVR4nGMAAQAABQABDQottAAAAABJRU5ErkJggg=="
    )

    @Test
    fun singleChunkRoundTripMatchesGoldenDigest() {
        val image = PreparedClipboardImage(
            bytes = png,
            mimeType = "image/png",
            width = 1,
            height = 1,
            sha256 = ClipboardDigest.sha256(png),
        )
        assertEquals("ebf4f635a17d10d6eb46ba680b70142419aa3220f228001a036d311a22ee9d2a", image.sha256)
        val chunks = ClipboardImageChunks.split(image, transferId = "550e8400-e29b-41d4-a716-446655440099")
        assertEquals(1, chunks.size)
        assertEquals(0, chunks[0].chunkIndex)
        val decoded = ClipboardImageChunks.decodeChunk(chunks[0])
        assertArrayEquals(png, decoded)
    }

    @Test
    fun assemblerRebuildsMultiChunkImage() {
        val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
        val chunks = ClipboardImageChunks.split(image, chunkSize = 35)
        assertTrue(chunks.size >= 2)
        val assembler = ClipboardImageAssembler()
        var last = assembler.ingest(chunks[0], "2026-12-19T13:00:00.000Z", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
        assertEquals(false, last.isComplete)
        for (chunk in chunks.drop(1)) {
            last = assembler.ingest(chunk, "2026-12-19T13:00:00.000Z", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
        }
        assertTrue(last.isComplete)
        assertArrayEquals(png, last.assembled())
    }

    @Test
    fun assemblerEvictsOldestTransferWhenCapExceeded() {
        val assembler = ClipboardImageAssembler()
        val ids = (0 until 5).map { "550e8400-e29b-41d4-a716-44665544009$it" }
        for (id in ids) {
            val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
            val chunks = ClipboardImageChunks.split(image, transferId = id, chunkSize = 35)
            assertTrue(chunks.size >= 2)
            assembler.ingest(chunks[0], "2026-12-19T13:00:00.000Z", "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb")
            assertTrue(assembler.inFlightCount <= ClipboardImageAssembler.MAX_IN_FLIGHT_TRANSFERS)
        }
        assertEquals(ClipboardImageAssembler.MAX_IN_FLIGHT_TRANSFERS, assembler.inFlightCount)
    }

    @Test
    fun decodeChunkRejectsOversizedDeclaredLengths() {
        val image = PreparedClipboardImage(png, "image/png", 1, 1, ClipboardDigest.sha256(png))
        val chunk = ClipboardImageChunks.split(image).single().copy(
            byteLength = MAX_CLIPBOARD_IMAGE_BYTES + 1,
        )
        var threw = false
        try {
            ClipboardImageChunks.decodeChunk(chunk)
        } catch (_: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}
