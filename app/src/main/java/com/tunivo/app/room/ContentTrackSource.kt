package com.tunivo.app.room

import android.content.ContentResolver
import android.net.Uri
import android.os.ParcelFileDescriptor
import java.io.FileInputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream

/** Reads a library song through its content URI. The file is only ever opened read-only. */
class ContentTrackSource(private val resolver: ContentResolver, private val uri: Uri) : TrackSource {
    override val sizeBytes: Long = measure()

    private fun measure(): Long {
        val declared = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: throw IOException("File is not readable")
        if (declared >= 0) return declared
        var total = 0L
        openRaw().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
            }
        }
        return total
    }

    private fun openRaw(): InputStream = resolver.openInputStream(uri) ?: throw IOException("File is not readable")

    override fun open(offset: Long): InputStream {
        val pfd: ParcelFileDescriptor = resolver.openFileDescriptor(uri, "r") ?: throw IOException("File is not readable")
        return try {
            val stream = FileInputStream(pfd.fileDescriptor)
            if (offset > 0) stream.channel.position(offset)
            object : FilterInputStream(stream) {
                override fun close() {
                    runCatching { super.close() }
                    runCatching { pfd.close() }
                }
            }
        } catch (e: Exception) {
            runCatching { pfd.close() }
            throw e
        }
    }
}
