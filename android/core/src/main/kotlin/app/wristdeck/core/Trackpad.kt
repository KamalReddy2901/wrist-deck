package app.wristdeck.core

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Velocity-dependent pointer gain, like a laptop trackpad: slow finger motion maps close to
 * 1:1 for precise targeting, fast flicks are amplified so a small watch screen can cross a
 * large display in one swipe. Input is in watch dp, output in Mac points.
 */
class PointerAcceleration(
    /** Overall multiplier the user adjusts (0.5 .. 3.0). */
    var sensitivity: Float = 1.0f,
    /** How strongly speed increases gain (0 = linear, 1 = default, 2 = strong). */
    var acceleration: Float = 1.0f,
) {
    private var smoothedSpeed = 0f // dp per ms

    fun reset() { smoothedSpeed = 0f }

    fun gainFor(speedDpPerMs: Float): Float {
        val lo = 1.6f
        val hi = 1.6f + 5.4f * acceleration
        val t = ((speedDpPerMs - 0.04f) / (1.2f - 0.04f)).coerceIn(0f, 1f)
        val smooth = t * t * (3 - 2 * t)
        return sensitivity * (lo + (hi - lo) * smooth)
    }

    /** [dtMs] is the time since the previous sample of the same stroke. */
    fun apply(dxDp: Float, dyDp: Float, dtMs: Float, out: FloatArray) {
        val dist = hypot(dxDp, dyDp)
        val dt = dtMs.coerceIn(4f, 50f)
        val speed = dist / dt
        // Light smoothing so one jittery sample does not spike the gain.
        smoothedSpeed = if (smoothedSpeed == 0f) speed else smoothedSpeed * 0.5f + speed * 0.5f
        val g = gainFor(smoothedSpeed)
        out[0] = dxDp * g
        out[1] = dyDp * g
    }
}

/** What the gesture recogniser asks for. Implemented by the trackpad screen. */
interface GestureSink {
    /** Finger motion in watch dp with the time since the previous sample. */
    fun move(dxDp: Float, dyDp: Float, dtMs: Float)
    /** Two-finger motion in watch dp (raw finger direction; the sink maps it to scroll). */
    fun scroll(dxDp: Float, dyDp: Float)
    fun click(button: Int, clicks: Int)
    fun buttonDown(button: Int, clicks: Int)
    fun buttonUp(button: Int, clicks: Int)
    fun feedback(kind: Feedback)

    enum class Feedback { CLICK, RIGHT_CLICK, DRAG_START, DRAG_END }
}

/**
 * Turns raw multi-touch samples into trackpad gestures. Pure Kotlin with explicit timestamps so
 * it is unit-tested on the JVM. Feed it the full set of pressed pointers after every touch event,
 * and call [onTimeout] when [deadline] passes (for long press and tap-and-hold drag).
 *
 *  - one finger moves        → pointer motion (lifting and re-placing never jumps the cursor)
 *  - tap                     → left click, sent immediately on lift (no waiting for a double)
 *  - tap, tap                → double click (click count 2, macOS sees a real double click)
 *  - tap, then touch-and-move or touch-and-hold → left drag until lift
 *  - press and hold still    → right click
 *  - two-finger tap          → right click
 *  - two fingers move        → scroll
 */
class TrackpadGestures(
    private val sink: GestureSink,
    var config: Config = Config(),
) {
    data class Config(
        val touchSlopDp: Float = 5f,
        val doubleTapMs: Long = 300,
        val doubleTapSlopDp: Float = 24f,
        val longPressMs: Long = 500,
        val dragHoldMs: Long = 170,
        val twoFingerTapMs: Long = 250,
    )

    data class Pointer(val id: Long, val x: Float, val y: Float)

    private enum class S { IDLE, PRESSED, MOVING, SCROLLING, CONSUMED }

    private var state = S.IDLE
    private var trackId = 0L
    private var downX = 0f; private var downY = 0f
    private var lastX = 0f; private var lastY = 0f
    private var lastT = 0L
    private var downT = 0L
    private var secondTap = false
    private var dragging = false
    private var scrollStartT = 0L
    private var scrollTravel = 0f
    private var maxPointers = 0

    private var lastTapUpT = Long.MIN_VALUE / 2
    private var lastTapX = 0f; private var lastTapY = 0f
    private var clickCount = 0

    /** When [onTimeout] should next be called, or null. */
    var deadline: Long? = null
        private set

    val isDragging get() = dragging

    fun onPointers(pointers: List<Pointer>, t: Long) {
        when (state) {
            S.IDLE -> if (pointers.isNotEmpty()) begin(pointers, t)
            S.PRESSED -> pressed(pointers, t)
            S.MOVING -> moving(pointers, t)
            S.SCROLLING -> scrolling(pointers, t)
            S.CONSUMED -> if (pointers.isEmpty()) reset()
        }
    }

    fun onTimeout(t: Long) {
        val d = deadline ?: return
        if (t < d || state != S.PRESSED) return
        deadline = null
        if (secondTap) {
            startDrag()
            state = S.MOVING
        } else {
            sink.click(Proto.BUTTON_RIGHT, 1)
            sink.feedback(GestureSink.Feedback.RIGHT_CLICK)
            lastTapUpT = Long.MIN_VALUE / 2
            state = S.CONSUMED
        }
    }

    /** The system took the touch stream away (e.g. palm, screen off). Never leave a button held. */
    fun cancel() {
        if (dragging) {
            sink.buttonUp(Proto.BUTTON_LEFT, 1)
            sink.feedback(GestureSink.Feedback.DRAG_END)
        }
        reset()
        lastTapUpT = Long.MIN_VALUE / 2
    }

    private fun reset() {
        state = S.IDLE
        dragging = false
        deadline = null
        maxPointers = 0
    }

    private fun begin(pointers: List<Pointer>, t: Long) {
        val p = pointers[0]
        trackId = p.id
        downX = p.x; downY = p.y; lastX = p.x; lastY = p.y
        downT = t; lastT = t
        maxPointers = pointers.size
        secondTap = t - lastTapUpT <= config.doubleTapMs &&
            hypot(p.x - lastTapX, p.y - lastTapY) <= config.doubleTapSlopDp
        if (pointers.size >= 2) { startScroll(pointers, t); return }
        state = S.PRESSED
        deadline = t + if (secondTap) config.dragHoldMs else config.longPressMs
    }

    private fun pressed(pointers: List<Pointer>, t: Long) {
        if (pointers.size >= 2) { deadline = null; startScroll(pointers, t); return }
        val p = pointers.firstOrNull { it.id == trackId }
        if (p == null) { // lifted without moving: a tap
            deadline = null
            clickCount = if (secondTap) minOf(clickCount + 1, 3) else 1
            sink.click(Proto.BUTTON_LEFT, clickCount)
            sink.feedback(GestureSink.Feedback.CLICK)
            lastTapUpT = t; lastTapX = downX; lastTapY = downY
            reset()
            if (pointers.isNotEmpty()) state = S.CONSUMED
            return
        }
        if (hypot(p.x - downX, p.y - downY) > config.touchSlopDp) {
            deadline = null
            if (secondTap) startDrag()
            // Start motion from here, not from the touch-down point, so crossing the slop
            // never produces a jump.
            lastX = p.x; lastY = p.y; lastT = t
            state = S.MOVING
        }
    }

    private fun startDrag() {
        dragging = true
        sink.buttonDown(Proto.BUTTON_LEFT, 1)
        sink.feedback(GestureSink.Feedback.DRAG_START)
    }

    private fun moving(pointers: List<Pointer>, t: Long) {
        val p = pointers.firstOrNull { it.id == trackId }
        if (p == null) {
            if (dragging) {
                sink.buttonUp(Proto.BUTTON_LEFT, 1)
                sink.feedback(GestureSink.Feedback.DRAG_END)
            }
            lastTapUpT = Long.MIN_VALUE / 2 // a lift after motion never starts a double tap
            reset()
            if (pointers.isNotEmpty()) state = S.CONSUMED
            return
        }
        if (pointers.size >= 2 && !dragging) { startScroll(pointers, t); return }
        val dx = p.x - lastX
        val dy = p.y - lastY
        if (dx != 0f || dy != 0f) sink.move(dx, dy, (t - lastT).toFloat())
        lastX = p.x; lastY = p.y; lastT = t
    }

    private fun startScroll(pointers: List<Pointer>, t: Long) {
        val (cx, cy) = centroid(pointers)
        lastX = cx; lastY = cy
        if (state != S.SCROLLING) { scrollStartT = t; scrollTravel = 0f }
        maxPointers = maxOf(maxPointers, pointers.size)
        state = S.SCROLLING
    }

    private fun scrolling(pointers: List<Pointer>, t: Long) {
        if (pointers.size < 2) {
            if (t - scrollStartT <= config.twoFingerTapMs && scrollTravel <= config.touchSlopDp * 2) {
                sink.click(Proto.BUTTON_RIGHT, 1)
                sink.feedback(GestureSink.Feedback.RIGHT_CLICK)
            }
            lastTapUpT = Long.MIN_VALUE / 2
            // Ignore the remaining finger until everything lifts, so it can't jerk the cursor.
            reset()
            if (pointers.isNotEmpty()) state = S.CONSUMED
            return
        }
        val (cx, cy) = centroid(pointers)
        val dx = cx - lastX
        val dy = cy - lastY
        lastX = cx; lastY = cy
        // A finger joining or leaving shifts the centroid; skip that one sample.
        if (pointers.size != maxPointers) { maxPointers = pointers.size; return }
        scrollTravel += sqrt(dx * dx + dy * dy)
        if (scrollTravel > config.touchSlopDp && (abs(dx) > 0f || abs(dy) > 0f)) sink.scroll(dx, dy)
    }

    private fun centroid(pointers: List<Pointer>): Pair<Float, Float> {
        var x = 0f; var y = 0f
        for (p in pointers) { x += p.x; y += p.y }
        return x / pointers.size to y / pointers.size
    }
}
