package app.wristdeck.core

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * A JVM stand-in for the Mac companion's network side, written independently from the client
 * code paths, used to test the watch against the protocol end to end over real loopback TCP.
 * It mirrors mac/Sources/WristDeckCore/Server.swift.
 */
class FakeMac(var pairingOpen: Boolean = true, var approve: Boolean = true) : AutoCloseable {
    val macId = Crypto.randomBytes(16)
    val devices = mutableMapOf<String, ByteArray>() // deviceId hex -> ltk
    val received = LinkedBlockingQueue<ByteArray>()
    val shownCodes = CopyOnWriteArrayList<String>()
    @Volatile var held = mutableSetOf<String>()
    @Volatile var releasedOnDisconnect = 0
    private val server = ServerSocket(0)
    val address get() = InetSocketAddress("127.0.0.1", server.localPort)
    private val sockets = CopyOnWriteArrayList<Socket>()

    init {
        Thread({
            while (!server.isClosed) {
                val s = runCatching { server.accept() }.getOrNull() ?: break
                sockets += s
                Thread({ runCatching { handle(s) }; runCatching { s.close() } }, "fake-mac").apply { isDaemon = true; start() }
            }
        }, "fake-mac-accept").apply { isDaemon = true; start() }
    }

    fun dropAllConnections() = sockets.forEach { runCatching { it.close() } }

    override fun close() { server.close(); dropAllConnections() }

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    private fun handle(s: Socket) {
        s.tcpNoDelay = true
        val input = DataInputStream(s.getInputStream())
        val out = BufferedOutputStream(s.getOutputStream())
        val first = Records.read(input)
        when (first[0].toInt() and 0xff) {
            Proto.PAIR_HELLO -> pair(first, input, out)
            Proto.HELLO -> session(first, input, out)
        }
    }

    private fun error(out: BufferedOutputStream, code: Int) = Records.write(out, byteArrayOf(Proto.ERROR.toByte(), code.toByte()))

    private fun pair(hello: ByteArray, input: DataInputStream, out: BufferedOutputStream) {
        if (!pairingOpen) return error(out, Proto.ERR_NOT_PAIRING)
        val r = Reader(hello, 1)
        r.u8()
        val deviceId = r.bytes(16)
        r.string()
        val commit = r.bytes(32)
        val kp = Crypto.generateX25519()
        val key = Writer().u8(Proto.PAIR_KEY).u8(Proto.VERSION).bytes(macId).string("Test Mac")
            .bytes(kp.publicRaw).bytes(Crypto.randomBytes(16)).build()
        Records.write(out, key)
        val reveal = Records.read(input)
        val rr = Reader(reveal, 1)
        val pubW = rr.bytes(32)
        val nonceW = rr.bytes(16)
        check(Crypto.constantTimeEquals(commit, Kdf.commit(pubW, nonceW))) { "commitment mismatch" }
        val th = Crypto.sha256(hello, key, reveal)
        val keys = Kdf.pairKeys(Crypto.agree(kp, pubW), th)
        shownCodes += keys.sas
        val status = if (approve) 0 else 1
        Records.write(out, Writer().u8(Proto.PAIR_RESULT).u8(status)
            .bytes(Crypto.hmac(keys.confirm, Proto.ROLE_MAC, th, byteArrayOf(status.toByte()))).build())
        if (status != 0) return
        val done = Reader(Records.read(input), 1).bytes(32)
        check(Crypto.constantTimeEquals(done, Crypto.hmac(keys.confirm, Proto.ROLE_WATCH, th)))
        devices[hex(deviceId)] = keys.ltk
    }

    private fun session(hello: ByteArray, input: DataInputStream, out: BufferedOutputStream) {
        val r = Reader(hello, 1)
        r.u8()
        val deviceId = r.bytes(16)
        val ephW = r.bytes(32)
        val ltk = devices[hex(deviceId)] ?: return error(out, Proto.ERR_UNKNOWN_DEVICE)
        val eph = Crypto.generateX25519()
        val ackNoTag = Writer().u8(Proto.HELLO_ACK).u8(Proto.VERSION).bytes(macId).bytes(eph.publicRaw)
            .bytes(Crypto.randomBytes(16)).build()
        val th = Crypto.sha256(hello, ackNoTag)
        Records.write(out, ackNoTag + Crypto.hmac(ltk, Proto.ROLE_MAC, th))
        val auth = Reader(Records.read(input), 1).bytes(32)
        check(Crypto.constantTimeEquals(auth, Crypto.hmac(ltk, Proto.ROLE_WATCH, th))) { "watch auth failed" }
        val keys = Kdf.sessionKeys(ltk, Crypto.agree(eph, ephW), th)
        val rx = RecordCipher(keys.watchToMac, encrypt = false)
        val tx = RecordCipher(keys.macToWatch, encrypt = true)
        Records.write(out, tx.process(byteArrayOf(Proto.READY.toByte(), (Proto.FLAG_ACCESSIBILITY or Proto.FLAG_INPUT_ENABLED).toByte())))
        try {
            while (true) {
                val msg = rx.process(Records.read(input))
                when (msg[0].toInt() and 0xff) {
                    Proto.PING -> {
                        val pong = ByteArray(17)
                        pong[0] = Proto.PONG.toByte()
                        System.arraycopy(msg, 1, pong, 1, 8)
                        Records.write(out, tx.process(pong))
                    }
                    Proto.BUTTON_DOWN -> { held.add("b${msg[1]}"); received.put(msg) }
                    Proto.BUTTON_UP -> { held.remove("b${msg[1]}"); received.put(msg) }
                    Proto.RELEASE_ALL -> { held.clear(); received.put(msg) }
                    Proto.BYE -> return
                    else -> received.put(msg)
                }
            }
        } finally {
            if (held.isNotEmpty()) { releasedOnDisconnect++; held.clear() }
        }
    }

    fun next(timeoutMs: Long = 2000): ByteArray? = received.poll(timeoutMs, TimeUnit.MILLISECONDS)
}
