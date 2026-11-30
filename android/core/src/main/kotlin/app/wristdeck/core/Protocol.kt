package app.wristdeck.core

import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.OutputStream

/**
 * Wrist Deck wire protocol v1. The authoritative description is docs/PROTOCOL.md; the Mac
 * implementation in mac/Sources/WristDeckCore/Protocol.swift must match this file byte for byte.
 */
object Proto {
    const val VERSION: Int = 1
    const val SERVICE_TYPE = "_wristdeck._tcp."
    const val DEFAULT_PORT = 47820
    const val MAX_RECORD = 1024

    // Handshake records (plaintext).
    const val PAIR_HELLO = 0x10
    const val PAIR_KEY = 0x11
    const val PAIR_REVEAL = 0x12
    const val PAIR_RESULT = 0x13
    const val PAIR_DONE = 0x14
    const val HELLO = 0x20
    const val HELLO_ACK = 0x21
    const val AUTH = 0x22
    const val ERROR = 0x2F

    // Error codes carried in ERROR.
    const val ERR_NOT_PAIRING = 1
    const val ERR_UNKNOWN_DEVICE = 2
    const val ERR_BAD_VERSION = 3
    const val ERR_DISABLED = 4
    const val ERR_BUSY = 5

    // Encrypted application messages.
    const val READY = 0x30
    const val KEY_TAP = 0x40
    const val KEY_DOWN = 0x41
    const val KEY_UP = 0x42
    const val MOVE = 0x50
    const val BUTTON_DOWN = 0x51
    const val BUTTON_UP = 0x52
    const val CLICK = 0x53
    const val SCROLL = 0x54
    const val RELEASE_ALL = 0x55
    const val PING = 0x60
    const val PONG = 0x61
    const val STATUS = 0x62
    const val BYE = 0x70

    // Keys and buttons. Only these are ever accepted by the Mac.
    const val KEY_LEFT = 1
    const val KEY_RIGHT = 2
    const val KEY_SPACE = 3
    const val BUTTON_LEFT = 1
    const val BUTTON_RIGHT = 2

    // STATUS / READY flags.
    const val FLAG_ACCESSIBILITY = 1
    const val FLAG_INPUT_ENABLED = 2

    /** Pointer and scroll deltas travel as signed 16-bit fixed point with 4 fractional bits. */
    const val FIXED_ONE = 16

    val LABEL_COMMIT = "wd commit v1".toByteArray()
    const val INFO_SAS = "wd sas v1"
    const val INFO_LTK = "wd ltk v1"
    const val INFO_CONFIRM = "wd pair confirm v1"
    const val INFO_SESSION = "wd session v1"
    val ROLE_MAC = byteArrayOf('M'.code.toByte())
    val ROLE_WATCH = byteArrayOf('W'.code.toByte())

    fun keyTap(key: Int) = byteArrayOf(KEY_TAP.toByte(), key.toByte())
    fun keyDown(key: Int) = byteArrayOf(KEY_DOWN.toByte(), key.toByte())
    fun keyUp(key: Int) = byteArrayOf(KEY_UP.toByte(), key.toByte())
    fun move(dx: Int, dy: Int) = byteArrayOf(MOVE.toByte(), (dx shr 8).toByte(), dx.toByte(), (dy shr 8).toByte(), dy.toByte())
    fun scroll(dx: Int, dy: Int) = byteArrayOf(SCROLL.toByte(), (dx shr 8).toByte(), dx.toByte(), (dy shr 8).toByte(), dy.toByte())
    fun buttonDown(button: Int, clicks: Int) = byteArrayOf(BUTTON_DOWN.toByte(), button.toByte(), clicks.toByte())
    fun buttonUp(button: Int, clicks: Int) = byteArrayOf(BUTTON_UP.toByte(), button.toByte(), clicks.toByte())
    fun click(button: Int, clicks: Int) = byteArrayOf(CLICK.toByte(), button.toByte(), clicks.toByte())
    fun releaseAll() = byteArrayOf(RELEASE_ALL.toByte())
    fun bye() = byteArrayOf(BYE.toByte())
    fun ping(micros: Long): ByteArray = ByteArray(9).also { it[0] = PING.toByte(); putLong(it, 1, micros) }

    fun putLong(b: ByteArray, off: Int, v: Long) {
        for (i in 0 until 8) b[off + i] = (v ushr (56 - 8 * i)).toByte()
    }

    fun getLong(b: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) v = (v shl 8) or (b[off + i].toLong() and 0xff)
        return v
    }

    fun getInt(b: ByteArray, off: Int): Int =
        ((b[off].toInt() and 0xff) shl 24) or ((b[off + 1].toInt() and 0xff) shl 16) or
            ((b[off + 2].toInt() and 0xff) shl 8) or (b[off + 3].toInt() and 0xff)

    fun getShort(b: ByteArray, off: Int): Int = ((b[off].toInt() shl 8) or (b[off + 1].toInt() and 0xff)).toShort().toInt()
}

/** Length-prefixed records: u16 big-endian length, then that many bytes. */
object Records {
    fun write(out: OutputStream, body: ByteArray) {
        require(body.size <= Proto.MAX_RECORD + 16)
        val buf = ByteArray(2 + body.size)
        buf[0] = (body.size shr 8).toByte()
        buf[1] = body.size.toByte()
        System.arraycopy(body, 0, buf, 2, body.size)
        out.write(buf) // one write per record so TCP_NODELAY sends it as one segment
        out.flush()
    }

    fun read(input: DataInputStream): ByteArray {
        val len = try {
            input.readUnsignedShort()
        } catch (e: EOFException) {
            throw IOException("connection closed", e)
        }
        if (len == 0 || len > Proto.MAX_RECORD + 16) throw IOException("bad record length $len")
        val body = ByteArray(len)
        input.readFully(body)
        return body
    }
}

/** Small cursor for parsing handshake bodies; throws ProtocolException on malformed input. */
class ProtocolException(msg: String) : IOException(msg)

class Reader(private val b: ByteArray, private var pos: Int = 0) {
    fun u8(): Int = if (pos < b.size) b[pos++].toInt() and 0xff else throw ProtocolException("truncated")
    fun bytes(n: Int): ByteArray {
        if (pos + n > b.size) throw ProtocolException("truncated")
        return b.copyOfRange(pos, pos + n).also { pos += n }
    }
    fun string(): String = String(bytes(u8()), Charsets.UTF_8)
    fun end() { if (pos != b.size) throw ProtocolException("trailing bytes") }
}

class Writer {
    private val out = java.io.ByteArrayOutputStream()
    fun u8(v: Int) = apply { out.write(v) }
    fun bytes(b: ByteArray) = apply { out.write(b) }
    fun string(s: String) = apply {
        val b = s.toByteArray(Charsets.UTF_8).let { if (it.size > 64) it.copyOf(64) else it }
        out.write(b.size); out.write(b)
    }
    fun build(): ByteArray = out.toByteArray()
}
