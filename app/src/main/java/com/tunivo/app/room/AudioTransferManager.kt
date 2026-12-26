package com.tunivo.app.room

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.currentCoroutineContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.security.MessageDigest

class TransferException(message: String, val retryable: Boolean = true) : IOException(message)

/** One open data connection to the host: a request goes out on [output], frames come back on [input]. */
class DataLink(val input: InputStream, val output: OutputStream, private val closer: () -> Unit) : AutoCloseable {
    override fun close() = closer()
}

/**
 * Moves one selected track from the host to a receiver, in chunks, over its own connection so it can
 * never delay control traffic. Receivers write to a `.part` file inside the app cache and resume from
 * its length after an interruption; the finished file is verified against the host's SHA-256 before it
 * is ever played. The user's original file is only read, never copied or modified.
 */
class AudioTransferManager(private val cacheDir: File) {
    init {
        cacheDir.mkdirs()
    }

    fun finalFile(offer: TrackOffer) = File(cacheDir, "${offer.trackId}.${offer.extension}")

    private fun partFile(offer: TrackOffer) = File(cacheDir, "${offer.trackId}.part")

    /** A previously verified copy of this exact track, if one is still on disk. */
    fun cached(offer: TrackOffer): File? = finalFile(offer).takeIf { it.isFile && it.length() == offer.sizeBytes }

    /** Deletes everything except the track currently in use. */
    fun prune(keepTrackId: String?) {
        cacheDir.listFiles()?.forEach { f -> if (keepTrackId == null || !f.name.startsWith("$keepTrackId.")) f.delete() }
    }

    fun bytesOnDisk(): Long = cacheDir.listFiles()?.sumOf { it.length() } ?: 0L

    // ---- host side ---------------------------------------------------------------------------

    /** Streams [source] from [offset] as chunk frames followed by an end frame. */
    fun serve(output: OutputStream, source: TrackSource, offset: Long) {
        if (offset < 0 || offset > source.sizeBytes) throw TransferException("Bad offset", retryable = false)
        val buffer = ByteArray(8 + Wire.CHUNK_BYTES)
        var position = offset
        source.open(offset).use { input ->
            while (true) {
                val read = input.read(buffer, 8, Wire.CHUNK_BYTES)
                if (read < 0) break
                ByteBuffer.wrap(buffer, 0, 8).putLong(position)
                FrameCodec.write(output, Wire.FRAME_CHUNK, buffer, 0, 8 + read)
                position += read
            }
        }
        FrameCodec.write(output, Wire.FRAME_END, Msg.of("END", "total" to position).toBytes())
        output.flush()
    }

    // ---- receiver side -----------------------------------------------------------------------

    /**
     * Downloads [offer], retrying with resume after a broken connection. [connect] opens a fresh
     * authenticated data link each time. [onProgress] gets (bytesDone, bytesTotal).
     */
    suspend fun fetch(
        offer: TrackOffer,
        maxAttempts: Int = 5,
        connect: suspend () -> DataLink,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): File {
        cached(offer)?.let { onProgress(offer.sizeBytes, offer.sizeBytes); return it }
        prune(offer.trackId)
        // File.usableSpace reports 0 for a directory that does not exist yet.
        cacheDir.mkdirs()
        if (cacheDir.usableSpace < offer.sizeBytes + MIN_FREE_BYTES) {
            throw TransferException("Not enough free storage for this track", retryable = false)
        }
        val part = partFile(offer)
        var lastError: Exception? = null
        var attempt = 0
        var restarted = false
        while (attempt < maxAttempts) {
            currentCoroutineContext().ensureActive()
            try {
                receiveOnce(offer, part, connect, onProgress)
                if (!verify(part, offer)) {
                    part.delete()
                    if (restarted) throw TransferException("The received file failed its integrity check", retryable = false)
                    restarted = true
                    continue
                }
                val done = finalFile(offer)
                done.delete()
                if (!part.renameTo(done)) throw TransferException("Could not store the received track", retryable = false)
                return done
            } catch (e: CancellationException) {
                throw e
            } catch (e: TransferException) {
                if (!e.retryable) throw e
                lastError = e
            } catch (e: IOException) {
                lastError = e
            }
            attempt++
            delay(400L shl minOf(attempt, 4))
        }
        throw TransferException("Transfer interrupted: ${lastError?.message ?: "connection lost"}")
    }

    private suspend fun receiveOnce(offer: TrackOffer, part: File, connect: suspend () -> DataLink, onProgress: (Long, Long) -> Unit) {
        var have = if (part.isFile) part.length() else 0L
        if (have > offer.sizeBytes) {
            part.delete()
            have = 0
        }
        if (have == offer.sizeBytes) return
        connect().use { link ->
            link.output.writeMsg(Msg.of(MsgType.TRACK_FETCH, "trackId" to offer.trackId, "offset" to have))
            RandomAccessFile(part, "rw").use { file ->
                file.setLength(have)
                file.seek(have)
                var expected = have
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val frame = FrameCodec.read(link.input)
                    when (frame.type) {
                        Wire.FRAME_CHUNK -> {
                            if (frame.payload.size < 8) throw ProtocolException("Short chunk")
                            val at = ByteBuffer.wrap(frame.payload, 0, 8).long
                            if (at != expected) throw ProtocolException("Out-of-order chunk")
                            val n = frame.payload.size - 8
                            if (expected + n > offer.sizeBytes) throw ProtocolException("More data than announced")
                            file.write(frame.payload, 8, n)
                            expected += n
                            onProgress(expected, offer.sizeBytes)
                        }
                        Wire.FRAME_END -> {
                            if (expected != offer.sizeBytes) throw TransferException("Transfer ended early")
                            return
                        }
                        Wire.FRAME_CONTROL -> {
                            val msg = Msg.parse(frame.payload)
                            if (msg?.type == MsgType.ERROR) throw TransferException(msg.str("reason", "Host refused the transfer"), retryable = false)
                            throw ProtocolException("Unexpected message during transfer")
                        }
                    }
                }
            }
        }
    }

    private fun verify(file: File, offer: TrackOffer): Boolean {
        if (file.length() != offer.sizeBytes) return false
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return RoomCrypto.constantTimeEquals(RoomCrypto.sha256Hex(digest), offer.sha256)
    }

    companion object {
        private const val MIN_FREE_BYTES = 32L * 1024 * 1024

        fun sha256Hex(source: TrackSource): String {
            val digest = MessageDigest.getInstance("SHA-256")
            source.open(0).use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    digest.update(buf, 0, n)
                }
            }
            return RoomCrypto.sha256Hex(digest)
        }
    }
}
