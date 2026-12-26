package com.tunivo.app.room

import org.json.JSONArray
import org.json.JSONObject
import java.io.DataInputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** Wire-level constants. Bump [VERSION] for any incompatible change; peers refuse other versions. */
object Wire {
    const val VERSION = 1
    const val FRAME_CONTROL = 1
    const val FRAME_CHUNK = 2
    const val FRAME_END = 3
    const val MAX_CONTROL_BYTES = 64 * 1024
    const val MAX_CHUNK_BYTES = 256 * 1024
    const val CHUNK_BYTES = 64 * 1024
}

/** Message type names. The first block is the public protocol; the second are transport details. */
object MsgType {
    const val ROOM_CREATED = "ROOM_CREATED"
    const val ROOM_JOIN_REQUEST = "ROOM_JOIN_REQUEST"
    const val ROOM_JOIN_ACCEPTED = "ROOM_JOIN_ACCEPTED"
    const val ROOM_JOIN_REJECTED = "ROOM_JOIN_REJECTED"
    const val MEMBER_CONNECTED = "MEMBER_CONNECTED"
    const val MEMBER_DISCONNECTED = "MEMBER_DISCONNECTED"
    const val TRACK_SELECTED = "TRACK_SELECTED"
    const val TRACK_READY = "TRACK_READY"
    const val PLAY = "PLAY"
    const val PAUSE = "PAUSE"
    const val SEEK = "SEEK"
    const val NEXT = "NEXT"
    const val PREVIOUS = "PREVIOUS"
    const val SYNC_UPDATE = "SYNC_UPDATE"
    const val HEARTBEAT = "HEARTBEAT"
    const val LEAVE_ROOM = "LEAVE_ROOM"

    const val HELLO = "HELLO"
    const val DATA_ATTACH = "DATA_ATTACH"
    const val DATA_ACCEPTED = "DATA_ACCEPTED"
    const val TRACK_FETCH = "TRACK_FETCH"
    const val TRANSFER_PROGRESS = "TRANSFER_PROGRESS"
    const val CLOCK_PING = "CLOCK_PING"
    const val CLOCK_PONG = "CLOCK_PONG"
    const val ERROR = "ERROR"
}

class ProtocolException(message: String) : IOException(message)

class Frame(val type: Int, val payload: ByteArray)

/** `[type:1][length:4 big-endian][payload]`. Reading refuses anything oversized or of unknown type. */
object FrameCodec {
    fun write(out: OutputStream, type: Int, payload: ByteArray, offset: Int = 0, length: Int = payload.size) {
        val header = byteArrayOf(
            type.toByte(),
            (length ushr 24).toByte(), (length ushr 16).toByte(), (length ushr 8).toByte(), length.toByte(),
        )
        out.write(header)
        out.write(payload, offset, length)
    }

    fun read(input: InputStream): Frame {
        val data = if (input is DataInputStream) input else DataInputStream(input)
        val type = data.readUnsignedByte()
        val length = data.readInt()
        val limit = when (type) {
            Wire.FRAME_CONTROL -> Wire.MAX_CONTROL_BYTES
            Wire.FRAME_CHUNK -> Wire.MAX_CHUNK_BYTES
            Wire.FRAME_END -> Wire.MAX_CONTROL_BYTES
            else -> throw ProtocolException("Unknown frame type $type")
        }
        if (length < 0 || length > limit) throw ProtocolException("Frame of $length bytes exceeds the limit")
        val payload = ByteArray(length)
        data.readFully(payload)
        return Frame(type, payload)
    }
}

/** A control message: a type name and a flat-ish JSON body. Accessors never throw on bad input. */
class Msg(val type: String, val body: JSONObject = JSONObject()) {
    fun str(key: String, default: String = ""): String = if (body.has(key) && !body.isNull(key)) body.optString(key, default) else default
    fun long(key: String, default: Long = 0L): Long = body.optLong(key, default)
    fun int(key: String, default: Int = 0): Int = body.optInt(key, default)
    fun bool(key: String, default: Boolean = false): Boolean = body.optBoolean(key, default)
    fun obj(key: String): JSONObject? = body.optJSONObject(key)
    fun arr(key: String): JSONArray? = body.optJSONArray(key)

    fun toBytes(): ByteArray {
        val copy = JSONObject(body.toString())
        copy.put("v", Wire.VERSION)
        copy.put("t", type)
        return copy.toString().toByteArray(Charsets.UTF_8)
    }

    override fun toString(): String = "Msg($type)"

    companion object {
        fun of(type: String, vararg fields: Pair<String, Any?>): Msg {
            val json = JSONObject()
            for ((k, v) in fields) json.put(k, v ?: JSONObject.NULL)
            return Msg(type, json)
        }

        /** Returns null for anything that is not a well-formed message of the supported version. */
        fun parse(bytes: ByteArray): Msg? = try {
            val json = JSONObject(String(bytes, Charsets.UTF_8))
            val type = json.optString("t", "")
            if (type.isEmpty() || type.length > 40 || json.optInt("v", -1) != Wire.VERSION) null else Msg(type, json)
        } catch (_: Exception) {
            null
        }
    }
}

fun OutputStream.writeMsg(msg: Msg) {
    FrameCodec.write(this, Wire.FRAME_CONTROL, msg.toBytes())
    flush()
}

/** Reads frames until a control message arrives; malformed JSON is a protocol error, not a crash. */
fun InputStream.readMsg(): Msg {
    val frame = FrameCodec.read(this)
    if (frame.type != Wire.FRAME_CONTROL) throw ProtocolException("Expected a control frame")
    return Msg.parse(frame.payload) ?: throw ProtocolException("Malformed or unsupported message")
}
