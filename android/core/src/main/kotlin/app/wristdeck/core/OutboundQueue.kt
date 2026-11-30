package app.wristdeck.core

/**
 * Hand-off between the input thread (touch, buttons) and the socket writer thread.
 *
 * Discrete events (key taps, clicks, button down/up) are queued and never dropped or merged.
 * Continuous events (pointer move, scroll) are coalesced into one pending delta: if the writer
 * falls behind, many small moves become one bigger move instead of a growing backlog, so the
 * cursor never lags behind the finger. Ordering is preserved: a pending delta is flushed into
 * the queue before any discrete event, so a button-up always lands after the moves before it.
 *
 * Deltas are in 1/16 point fixed point (see Proto.FIXED_ONE).
 */
class OutboundQueue(private val maxDiscrete: Int = 256) {
    class Item(val body: ByteArray, val enqueuedNanos: Long)

    private val lock = Object()
    private val discrete = ArrayDeque<Item>()
    private var kind = 0 // 0 none, MOVE or SCROLL
    private var pendX = 0
    private var pendY = 0
    private var pendSince = 0L

    @Volatile var coalesced: Long = 0; private set
    @Volatile var continuousEnqueued: Long = 0; private set
    @Volatile var discreteDropped: Long = 0; private set

    /** Returns false if the queue is full (the link is wedged); callers treat that as not sent. */
    fun offer(body: ByteArray): Boolean = synchronized(lock) {
        flushContinuousLocked()
        if (discrete.size >= maxDiscrete) { discreteDropped++; return false }
        discrete.addLast(Item(body, System.nanoTime()))
        lock.notifyAll()
        true
    }

    fun addMove(dx: Int, dy: Int) = addContinuous(Proto.MOVE, dx, dy)
    fun addScroll(dx: Int, dy: Int) = addContinuous(Proto.SCROLL, dx, dy)

    private fun addContinuous(type: Int, dx: Int, dy: Int) {
        if (dx == 0 && dy == 0) return
        synchronized(lock) {
            continuousEnqueued++
            if (kind != 0 && kind != type) flushContinuousLocked()
            if (kind == type) coalesced++ else pendSince = System.nanoTime()
            kind = type
            pendX += dx
            pendY += dy
            lock.notifyAll()
        }
    }

    private fun flushContinuousLocked() {
        while (kind != 0) {
            val item = takeContinuousLocked() ?: break
            discrete.addLast(item)
        }
    }

    /** Builds at most one i16-sized record from the pending delta, keeping any remainder. */
    private fun takeContinuousLocked(): Item? {
        if (kind == 0) return null
        val x = pendX.coerceIn(-32767, 32767)
        val y = pendY.coerceIn(-32767, 32767)
        pendX -= x
        pendY -= y
        val body = if (kind == Proto.MOVE) Proto.move(x, y) else Proto.scroll(x, y)
        val item = Item(body, pendSince)
        if (pendX == 0 && pendY == 0) kind = 0
        return item
    }

    /** Blocks up to [timeoutMs]; returns null on timeout (the writer then sends a ping). */
    fun take(timeoutMs: Long): Item? = synchronized(lock) {
        val deadline = System.nanoTime() + timeoutMs * 1_000_000
        while (discrete.isEmpty() && kind == 0) {
            val waitMs = (deadline - System.nanoTime()) / 1_000_000
            if (waitMs <= 0) return null
            lock.wait(waitMs)
        }
        discrete.removeFirstOrNull() ?: takeContinuousLocked()
    }

    /** Called on disconnect: nothing queued while offline may be replayed after reconnecting. */
    fun clear() = synchronized(lock) {
        discrete.clear()
        kind = 0; pendX = 0; pendY = 0
    }

    /** Wakes a writer blocked in take() so it can notice shutdown. */
    fun wake() = synchronized(lock) { lock.notifyAll() }
}

/** Keeps sub-unit remainders so slow, small finger movements still add up to cursor motion. */
class FixedPointAccumulator {
    private var rx = 0.0
    private var ry = 0.0

    /** Adds a delta in points and returns the whole 1/16-point units to send, keeping the rest. */
    fun add(dx: Float, dy: Float, out: IntArray) {
        rx += dx * Proto.FIXED_ONE
        ry += dy * Proto.FIXED_ONE
        val ix = rx.toInt() // truncates toward zero, remainder keeps its sign
        val iy = ry.toInt()
        rx -= ix
        ry -= iy
        out[0] = ix
        out[1] = iy
    }

    fun reset() { rx = 0.0; ry = 0.0 }
}
