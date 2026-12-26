package com.tunivo.app.room

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Reads a QR code from a camera frame's brightness (Y) plane. Pure ZXing, so it works on any phone
 * with a camera and needs no Google Play services. A reader keeps no state between frames but is
 * not thread-safe, so each analysis thread uses its own.
 */
class QrDecoder {
    private val reader = QRCodeReader()
    private val hints = mapOf(DecodeHintType.TRY_HARDER to true, DecodeHintType.CHARACTER_SET to "UTF-8")

    /** [luma] holds [height] rows of [rowStride] bytes, the first [width] of each being pixels. */
    fun decode(luma: ByteArray, width: Int, height: Int, rowStride: Int = width): String? {
        if (width <= 0 || height <= 0 || rowStride < width || luma.size < rowStride * (height - 1) + width) return null
        val source = PlanarYUVLuminanceSource(luma, rowStride, height, 0, 0, width, height, false)
        return decode(source) ?: decode(source.invert())
    }

    private fun decode(source: LuminanceSource): String? {
        for (binarizer in arrayOf(::HybridBinarizer, ::GlobalHistogramBinarizer)) {
            try {
                return reader.decode(BinaryBitmap(binarizer(source)), hints).text
            } catch (_: Exception) {
                // No code in this frame, or one too blurry to read: wait for the next frame.
            } finally {
                reader.reset()
            }
        }
        return null
    }
}
