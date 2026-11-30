package app.wristdeck.core

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import javax.net.SocketFactory

/**
 * Persistent, authenticated, encrypted TCP link to the Mac companion.
 *
 * One TCP connection lives for the whole session (no per-press connections). TCP_NODELAY is on
 * and each record is a single write, so a key press leaves the watch immediately. The traffic
 * class is set to DSCP EF so Wi-Fi WMM puts it in the voice queue where the AP supports it.
 *
 * Threads: a connection thread (connect, handshake, then read pongs) and a writer thread
 * (drain [OutboundQueue], encrypt, write, send a ping every second when idle).
 */
class TcpTransport(
    private val pairingProvider: () -> Pairing?,
    /** Candidate addresses in preference order (fresh Bonjour result first, then last known). */
    private val endpoints: () -> List<InetSocketAddress>,
    private val socketFactory: () -> SocketFactory = { SocketFactory.getDefault() },
    private val onEndpointWorked: (InetSocketAddress) -> Unit = {},
    private val log: (String) -> Unit = {},
) : InputTransport {

    override val diagnostics = Diagnostics()
    @Volatile override var status = LinkStatus(LinkState.IDLE); private set
    @Volatile override var listener: LinkListener? = null

    private val queue = OutboundQueue()
    private val accMove = FixedPointAccumulator()
    private val accScroll = FixedPointAccumulator()
    private val tmp = IntArray(2)

    @Volatile private var running = false
    @Volatile private var socket: Socket? = null
    @Volatile private var connected = false
    private var thread: Thread? = null

    private fun publish(s: LinkStatus) {
        status = s
        listener?.onStatus(s)
    }

    override fun start() {
        if (running) return
        running = true
        thread = Thread(::connectionLoop, "wd-conn").apply { isDaemon = true; start() }
    }

    override fun stop() {
        if (!running) return
        if (connected) {
            queue.clear()
            queue.offer(Proto.releaseAll())
            queue.offer(Proto.bye())
            // Give the writer a moment to flush BYE so the Mac releases input immediately.
            runCatching { Thread.sleep(30) }
        }
        running = false
        closeSocket()
        queue.wake()
        thread?.interrupt()
        thread = null
        publish(LinkStatus(LinkState.IDLE))
    }

    private fun closeSocket() {
        connected = false
        runCatching { socket?.close() }
        socket = null
    }

    // --- Input API ---------------------------------------------------------------------

    override fun keyTap(key: Int): Boolean = connected && queue.offer(Proto.keyTap(key))
    override fun click(button: Int, clicks: Int): Boolean = connected && queue.offer(Proto.click(button, clicks))
    override fun buttonDown(button: Int, clicks: Int): Boolean = connected && queue.offer(Proto.buttonDown(button, clicks))

    override fun buttonUp(button: Int, clicks: Int): Boolean {
        // Never silently drop a release. If offline, the Mac already released on disconnect.
        return connected && queue.offer(Proto.buttonUp(button, clicks))
    }

    /** Sends [count] extra pings 20 ms apart to collect a latency sample quickly. */
    fun pingBurst(count: Int = 100) {
        Thread({
            repeat(count) {
                if (!connected) return@Thread
                queue.offer(Proto.ping(0))
                Thread.sleep(20)
            }
        }, "wd-ping").apply { isDaemon = true; start() }
    }

    override fun releaseAll() {
        if (connected) queue.offer(Proto.releaseAll())
    }

    override fun move(dx: Float, dy: Float) {
        if (!connected) return
        synchronized(accMove) {
            accMove.add(dx, dy, tmp)
            queue.addMove(tmp[0], tmp[1])
        }
    }

    override fun scroll(dx: Float, dy: Float) {
        if (!connected) return
        synchronized(accScroll) {
            accScroll.add(dx, dy, tmp)
            queue.addScroll(tmp[0], tmp[1])
        }
    }

    // --- Connection ----------------------------------------------------------------------

    private fun connectionLoop() {
        var attempt = 0
        var lostAt = System.nanoTime()
        while (running) {
            val pairing = pairingProvider()
            if (pairing == null) {
                publish(LinkStatus(LinkState.NEEDS_PAIRING, detail = "Pair with your Mac"))
                running = false
                return
            }
            publish(LinkStatus(LinkState.CONNECTING, pairing.macName, if (attempt > 2) "Looking for ${pairing.macName}" else null))
            try {
                runSession(pairing, lostAt)
                attempt = 0
            } catch (e: HandshakeRejected) {
                log("rejected: ${e.code}")
                if (e.code == Proto.ERR_UNKNOWN_DEVICE) {
                    publish(LinkStatus(LinkState.NEEDS_PAIRING, pairing.macName, "Mac forgot this watch. Pair again"))
                    running = false
                    return
                }
                publish(LinkStatus(LinkState.CONNECTING, pairing.macName, if (e.code == Proto.ERR_DISABLED) "Input is off on Mac" else "Mac refused"))
            } catch (e: Exception) {
                log("link: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                if (connected) {
                    diagnostics.disconnects++
                    lostAt = System.nanoTime()
                }
                closeSocket()
                queue.clear()
                synchronized(accMove) { accMove.reset() }
                synchronized(accScroll) { accScroll.reset() }
            }
            if (!running) break
            val backoff = longArrayOf(0, 150, 400, 800, 1500, 2500)[minOf(attempt, 5)]
            attempt++
            try { Thread.sleep(backoff) } catch (_: InterruptedException) { }
        }
    }

    private fun connectAny(): Socket {
        var last: Exception = IOException("Mac not found")
        for (addr in endpoints()) {
            val s = socketFactory().createSocket()
            try {
                s.tcpNoDelay = true
                runCatching { s.trafficClass = 0xB8 } // DSCP EF
                s.keepAlive = true
                s.connect(addr, 1500)
                onEndpointWorked(addr)
                return s
            } catch (e: Exception) {
                runCatching { s.close() }
                last = e
            }
        }
        throw last
    }

    private fun runSession(pairing: Pairing, lostAt: Long) {
        val s = connectAny()
        socket = s
        s.soTimeout = 3000
        val input = DataInputStream(s.getInputStream().buffered(4096))
        val out = BufferedOutputStream(s.getOutputStream(), 2048)
        val session = ClientHandshake.session(input, out, pairing)

        val ready = session.rx.process(Records.read(input))
        if (ready.isEmpty() || (ready[0].toInt() and 0xff) != Proto.READY) throw ProtocolException("expected READY")
        val flags = if (ready.size > 1) ready[1].toInt() and 0xff else 0

        queue.clear()
        connected = true
        diagnostics.connects++
        diagnostics.reconnect.record((System.nanoTime() - lostAt) / 1000)
        publishConnected(pairing, flags)

        val writer = Thread({ writerLoop(s, out, session.tx) }, "wd-write").apply { isDaemon = true; start() }
        try {
            s.soTimeout = 4000 // pings every second; four silent seconds means the link is dead
            while (running) {
                val msg = try {
                    session.rx.process(Records.read(input))
                } catch (e: SocketTimeoutException) {
                    throw IOException("link timed out")
                }
                handleIncoming(pairing, msg)
            }
        } finally {
            connected = false
            queue.wake()
            writer.interrupt()
        }
    }

    private fun publishConnected(pairing: Pairing, flags: Int) {
        val detail = when {
            flags and Proto.FLAG_INPUT_ENABLED == 0 -> "Input is off on Mac"
            flags and Proto.FLAG_ACCESSIBILITY == 0 -> "Allow Accessibility on Mac"
            else -> null
        }
        publish(LinkStatus(LinkState.CONNECTED, pairing.macName, detail, flags))
    }

    private fun handleIncoming(pairing: Pairing, msg: ByteArray) {
        if (msg.isEmpty()) return
        when (msg[0].toInt() and 0xff) {
            Proto.PONG -> if (msg.size >= 17) {
                val sent = Proto.getLong(msg, 1)
                diagnostics.rtt.record(System.nanoTime() / 1000 - sent)
                diagnostics.macInjectP50 = Proto.getInt(msg, 9).toLong()
                diagnostics.macInjectP95 = Proto.getInt(msg, 13).toLong()
            }
            Proto.STATUS -> if (msg.size >= 2) publishConnected(pairing, msg[1].toInt() and 0xff)
            Proto.BYE -> throw IOException("Mac closed the session")
        }
    }

    private fun writerLoop(s: Socket, out: BufferedOutputStream, tx: RecordCipher) {
        try {
            var lastPing = 0L
            while (connected) {
                val item = queue.take(250)
                val now = System.nanoTime()
                if (item != null) {
                    // Burst pings are stamped at send time so queueing doesn't inflate the RTT.
                    if (item.body[0].toInt() == Proto.PING) Proto.putLong(item.body, 1, System.nanoTime() / 1000)
                    Records.write(out, tx.process(item.body))
                    diagnostics.dispatch.record((System.nanoTime() - item.enqueuedNanos) / 1000)
                }
                if (now - lastPing > 1_000_000_000L) {
                    Records.write(out, tx.process(Proto.ping(System.nanoTime() / 1000)))
                    lastPing = now
                }
            }
        } catch (e: Exception) {
            if (connected) log("write: ${e.message}")
            runCatching { s.close() } // wakes the reader, which tears down and reconnects
        }
    }

    companion object {
        /** One-off pairing connection. Returns credentials to store; throws on refusal. */
        fun pair(
            address: InetSocketAddress,
            deviceId: ByteArray,
            watchName: String,
            socketFactory: SocketFactory = SocketFactory.getDefault(),
            onCode: (String) -> Unit,
        ): Pairing {
            socketFactory.createSocket().use { s ->
                s.tcpNoDelay = true
                s.connect(address, 3000)
                s.soTimeout = 125_000 // the user has up to two minutes to confirm on the Mac
                val input = DataInputStream(s.getInputStream().buffered())
                val out = BufferedOutputStream(s.getOutputStream())
                return ClientHandshake.pair(input, out, deviceId, watchName, onCode)
            }
        }
    }
}
