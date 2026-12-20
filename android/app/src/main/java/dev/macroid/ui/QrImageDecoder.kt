package dev.macroid.ui

import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.ChecksumException
import com.google.zxing.DecodeHintType
import com.google.zxing.FormatException
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Decodes a QR payload from an 8-bit luminance plane. Kept free of Android
 * camera types so JVM unit tests can round-trip Macroid pairing URIs.
 */
object QrImageDecoder {
    private val reader = QRCodeReader()
    private val hints = mapOf(
        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
        DecodeHintType.TRY_HARDER to true
    )

    fun decode(
        width: Int,
        height: Int,
        luminance: ByteArray,
        rotationDegrees: Int = 0
    ): String? {
        if (width <= 0 || height <= 0 || luminance.size < width * height) return null
        val rotated = rotate(width, height, luminance, rotationDegrees)
        val source = PlanarYUVLuminanceSource(
            rotated.luminance,
            rotated.width,
            rotated.height,
            0,
            0,
            rotated.width,
            rotated.height,
            false
        )
        val bitmap = BinaryBitmap(HybridBinarizer(source))
        return try {
            synchronized(reader) {
                reader.decode(bitmap, hints).text
            }
        } catch (_: NotFoundException) {
            null
        } catch (_: ChecksumException) {
            null
        } catch (_: FormatException) {
            null
        } finally {
            synchronized(reader) {
                reader.reset()
            }
        }
    }

    fun copyLuminancePlane(
        width: Int,
        height: Int,
        rowStride: Int,
        plane: ByteArray
    ): ByteArray? {
        if (width <= 0 || height <= 0 || rowStride < width) return null
        if (plane.size < rowStride * (height - 1) + width) return null
        if (rowStride == width && plane.size >= width * height) {
            return if (plane.size == width * height) plane else plane.copyOf(width * height)
        }
        val packed = ByteArray(width * height)
        var src = 0
        var dst = 0
        repeat(height) {
            System.arraycopy(plane, src, packed, dst, width)
            src += rowStride
            dst += width
        }
        return packed
    }

    internal data class RotatedLuminance(
        val width: Int,
        val height: Int,
        val luminance: ByteArray
    )

    internal fun rotate(
        width: Int,
        height: Int,
        luminance: ByteArray,
        rotationDegrees: Int
    ): RotatedLuminance {
        val normalized = ((rotationDegrees % 360) + 360) % 360
        if (normalized == 0) {
            return RotatedLuminance(width, height, luminance)
        }
        val outWidth = if (normalized == 180) width else height
        val outHeight = if (normalized == 180) height else width
        val out = ByteArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val value = luminance[y * width + x]
                val (nx, ny) = when (normalized) {
                    90 -> (height - 1 - y) to x
                    180 -> (width - 1 - x) to (height - 1 - y)
                    270 -> y to (width - 1 - x)
                    else -> x to y
                }
                out[ny * outWidth + nx] = value
            }
        }
        return RotatedLuminance(outWidth, outHeight, out)
    }
}
