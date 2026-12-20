package dev.macroid.screen

import dev.macroid.protocol.ClipboardDigest
import dev.macroid.protocol.ScreenFrame
import java.util.Base64
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenFrameDecoderTest {
    private val jpeg = Base64.getDecoder().decode(
        "/9j/4AAQSkZJRgABAQEASABIAAD/2wBDAP//////////////////////////////////////////////////////////////////////////////////////wgALCAABAAEBAREA/8QAFBABAAAAAAAAAAAAAAAAAAAAAP/aAAgBAQABPxA="
    )

    @Test
    fun decodesValidJpegFrame() {
        val frame = ScreenFrame(
            frameId = "550e8400-e29b-41d4-a716-446655440301",
            width = 1,
            height = 1,
            sha256 = ClipboardDigest.sha256(jpeg),
            byteLength = jpeg.size,
            data = Base64.getEncoder().encodeToString(jpeg)
        )
        assertArrayEquals(jpeg, ScreenFrameDecoder.decode(frame))
    }

    @Test
    fun rejectsHashMismatch() {
        val frame = ScreenFrame(
            frameId = "550e8400-e29b-41d4-a716-446655440301",
            width = 1,
            height = 1,
            sha256 = "0".repeat(64),
            byteLength = jpeg.size,
            data = Base64.getEncoder().encodeToString(jpeg)
        )
        assertNull(ScreenFrameDecoder.decode(frame))
    }
}
