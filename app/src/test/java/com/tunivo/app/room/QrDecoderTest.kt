package com.tunivo.app.room

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Random

class QrDecoderTest {
    private val link = "tunivo://join?d=" + "eyJyIjoiYWJjZGVmMDEyMzQ1IiwibiI6IlJvb20iLCJoIjoiSG9zdCIsImEiOiIxOTIuMTY4LjQzLjEiLCJwIjo0NzgyMSwiayI6IkFBQUFBQUFBQUFBQUFBQUFBQUFBQUEiLCJlIjoxNzAwMDAwMDAwMDAwfQ"

    /** A camera-like frame: the code at [qrPx] pixels wide, centred in a grey [w] x [h] scene, with row padding. */
    private fun frame(text: String, qrPx: Int, w: Int, h: Int, stride: Int = w, invert: Boolean = false, noise: Int = 0, rotate: Boolean = false): ByteArray {
        val hints = mapOf(EncodeHintType.MARGIN to 2, EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
        val m = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, qrPx, qrPx, hints)
        val rnd = Random(7)
        val out = ByteArray(stride * h) { 0x80.toByte() }
        val ox = (w - qrPx) / 2
        val oy = (h - qrPx) / 2
        for (y in 0 until qrPx) for (x in 0 until qrPx) {
            val dark = if (rotate) m.get(y, qrPx - 1 - x) else m.get(x, y)
            var v = if (dark != invert) 30 else 225
            if (noise > 0) v = (v + rnd.nextInt(noise * 2 + 1) - noise).coerceIn(0, 255)
            out[(oy + y) * stride + ox + x] = v.toByte()
        }
        return out
    }

    @Test fun readsACleanCode() {
        assertEquals(link, QrDecoder().decode(frame(link, 480, 1280, 720), 1280, 720))
    }

    @Test fun readsWhenRowsArePaddedAsOnRealCameras() {
        assertEquals(link, QrDecoder().decode(frame(link, 480, 1280, 720, stride = 1344), 1280, 720, rowStride = 1344))
    }

    @Test fun readsASmallNoisyAndRotatedCode() {
        assertEquals(link, QrDecoder().decode(frame(link, 260, 1280, 720, noise = 40, rotate = true), 1280, 720))
    }

    @Test fun readsALightOnDarkCode() {
        assertEquals(link, QrDecoder().decode(frame(link, 480, 1280, 720, invert = true), 1280, 720))
    }

    @Test fun oneDecoderCanReadFrameAfterFrame() {
        val d = QrDecoder()
        val blank = ByteArray(640 * 480) { 0x80.toByte() }
        repeat(3) {
            assertNull(d.decode(blank, 640, 480))
            assertEquals("hello", d.decode(frame("hello", 300, 640, 480), 640, 480))
        }
    }

    @Test fun anEmptySceneAndBadSizesGiveNothing() {
        val d = QrDecoder()
        assertNull(d.decode(ByteArray(100), 640, 480))
        assertNull(d.decode(ByteArray(640 * 480), 0, 480))
        assertNull(d.decode(ByteArray(640 * 480) { 0x80.toByte() }, 640, 480))
    }
}
