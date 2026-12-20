package dev.macroid.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import dev.macroid.discovery.MacroidQrParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class QrImageDecoderTest {
    @Test
    fun decodesMacroidPairUriFromLuminance() {
        val payload =
            "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917" +
                "&deviceId=11111111-1111-4111-8111-111111111111&name=My%20Mac"
        val image = renderQr(payload, size = 240)
        val decoded = QrImageDecoder.decode(image.width, image.height, image.luminance)
        assertEquals(payload, decoded)
        val qr = MacroidQrParser().parse(decoded!!)
        assertEquals("my-mac.tailnet.ts.net", qr.host)
        assertEquals("482917", qr.pairingCode)
        assertEquals(17490, qr.port)
    }

    @Test
    fun decodesRotatedPairUri() {
        val payload =
            "macroid://pair?v=1&host=my-mac.tailnet.ts.net&port=17490&code=482917" +
                "&deviceId=11111111-1111-4111-8111-111111111111"
        val image = renderQr(payload, size = 240)
        val rotated = QrImageDecoder.rotate(image.width, image.height, image.luminance, 90)
        val decoded = QrImageDecoder.decode(
            width = rotated.width,
            height = rotated.height,
            luminance = rotated.luminance,
            rotationDegrees = 270
        )
        assertEquals(payload, decoded)
    }

    @Test
    fun copiesPaddedLuminanceRows() {
        val packed = QrImageDecoder.copyLuminancePlane(
            width = 2,
            height = 2,
            rowStride = 4,
            plane = byteArrayOf(1, 2, 9, 9, 3, 4, 8, 8)
        )
        assertNotNull(packed)
        assertEquals(listOf<Byte>(1, 2, 3, 4), packed!!.toList())
    }

    @Test
    fun rejectsBlankFrames() {
        assertNull(QrImageDecoder.decode(8, 8, ByteArray(64) { 0x7F }))
        assertNull(QrImageDecoder.copyLuminancePlane(0, 8, 8, ByteArray(64)))
    }

    private fun renderQr(payload: String, size: Int): RenderedQr {
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, size, size)
        val luminance = ByteArray(matrix.width * matrix.height)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                luminance[y * matrix.width + x] = if (matrix[x, y]) 0x00 else 0xFF.toByte()
            }
        }
        return RenderedQr(matrix.width, matrix.height, luminance)
    }

    private data class RenderedQr(
        val width: Int,
        val height: Int,
        val luminance: ByteArray
    )
}
