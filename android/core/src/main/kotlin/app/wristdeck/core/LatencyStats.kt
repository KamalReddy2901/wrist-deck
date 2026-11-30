package app.wristdeck.core

/**
 * Fixed-size ring of recent samples in microseconds. Recording is O(1) with no allocation so it
 * is safe on the input and socket threads; percentiles are computed only when the diagnostics
 * screen asks for them.
 */
class LatencyStats(private val capacity: Int = 512) {
    private val samples = LongArray(capacity)
    private var next = 0
    private var size = 0
    @Volatile var total: Long = 0; private set

    @Synchronized
    fun record(micros: Long) {
        samples[next] = micros
        next = (next + 1) % capacity
        if (size < capacity) size++
        total++
    }

    @Synchronized
    fun reset() { next = 0; size = 0; total = 0 }

    data class Summary(val count: Long, val p50: Long, val p95: Long, val p99: Long, val max: Long) {
        fun ms(v: Long) = "%.1f".format(v / 1000.0)
        override fun toString() = if (count == 0L) "no samples" else "p50 ${ms(p50)} · p95 ${ms(p95)} · max ${ms(max)} ms (n=$count)"
    }

    @Synchronized
    fun summary(): Summary {
        if (size == 0) return Summary(0, 0, 0, 0, 0)
        val sorted = samples.copyOf(size).also { it.sort() }
        fun pct(p: Double) = sorted[((size - 1) * p).toInt()]
        return Summary(total, pct(0.50), pct(0.95), pct(0.99), sorted[size - 1])
    }
}

/** Everything the watch's diagnostics screen shows. All latencies are microseconds. */
class Diagnostics {
    /** Watch → Mac → watch round trip of an encrypted ping on the live connection. */
    val rtt = LatencyStats()
    /** Touch event timestamp → handed to the transport (watch-side input processing). */
    val inputProcessing = LatencyStats()
    /** Handed to the transport → written to the socket (queueing + encryption + send). */
    val dispatch = LatencyStats()
    /** Link lost → link back (or first connect) in microseconds. */
    val reconnect = LatencyStats(capacity = 64)
    @Volatile var macInjectP50: Long = 0
    @Volatile var macInjectP95: Long = 0
    @Volatile var connects: Long = 0
    @Volatile var disconnects: Long = 0

    fun resetLatency() {
        rtt.reset(); inputProcessing.reset(); dispatch.reset()
    }
}
