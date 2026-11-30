package app.wristdeck.core

import app.wristdeck.core.TrackpadGestures.Pointer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureTest {
    private val events = mutableListOf<String>()
    private var moved = 0f
    private val sink = object : GestureSink {
        override fun move(dxDp: Float, dyDp: Float, dtMs: Float) { moved += dxDp; if (events.lastOrNull() != "move") events += "move" }
        override fun scroll(dxDp: Float, dyDp: Float) { if (events.lastOrNull() != "scroll") events += "scroll" }
        override fun click(button: Int, clicks: Int) { events += "click$button x$clicks" }
        override fun buttonDown(button: Int, clicks: Int) { events += "down$button" }
        override fun buttonUp(button: Int, clicks: Int) { events += "up$button" }
        override fun feedback(kind: GestureSink.Feedback) {}
    }
    private val g = TrackpadGestures(sink)
    private fun p(x: Float, y: Float, id: Long = 1) = Pointer(id, x, y)
    private fun at(t: Long, vararg ps: Pointer) { g.deadline?.let { if (t >= it) g.onTimeout(t) }; g.onPointers(ps.toList(), t) }

    @Test fun tapIsImmediateLeftClick() {
        at(0, p(50f, 50f)); at(80)
        assertEquals(listOf("click1 x1"), events)
    }

    @Test fun doubleTapIsClickCountTwo() {
        at(0, p(50f, 50f)); at(70); at(150, p(52f, 51f)); at(220)
        assertEquals(listOf("click1 x1", "click1 x2"), events)
    }

    @Test fun slowSecondTapIsNewSingleClick() {
        at(0, p(50f, 50f)); at(70); at(600, p(50f, 50f)); at(650)
        assertEquals(listOf("click1 x1", "click1 x1"), events)
    }

    @Test fun moveWithoutJumpAndNoClick() {
        at(0, p(50f, 50f)); at(16, p(53f, 50f)); at(32, p(60f, 50f)); at(48, p(70f, 50f)); at(60)
        assertEquals(listOf("move"), events)
        assertEquals(10f, moved, 0.01f) // motion counted from slop crossing (x=60), not touch-down
    }

    @Test fun liftAndRepositionDoesNotJump() {
        at(0, p(10f, 10f)); at(16, p(30f, 10f)); at(32, p(40f, 10f)); at(48)
        val before = moved
        at(500, p(150f, 150f, 2)); at(516, p(150f, 150f, 2)); at(530)
        // second touch never moved: no motion, and it counts as a click, not a jump to 150
        assertEquals(before, moved, 0.01f)
    }

    @Test fun longPressIsRightClick() {
        at(0, p(50f, 50f)); at(510, p(50f, 50f)); at(700)
        assertEquals(listOf("click2 x1"), events)
    }

    @Test fun tapThenTouchAndMoveDrags() {
        at(0, p(50f, 50f)); at(60); at(140, p(50f, 50f)); at(156, p(60f, 50f)); at(172, p(80f, 50f)); at(200)
        assertEquals(listOf("click1 x1", "down1", "move", "up1"), events)
    }

    @Test fun tapThenHoldStartsDragWithoutMoving() {
        at(0, p(50f, 50f)); at(60); at(140, p(50f, 50f)); at(400, p(50f, 50f)); at(420, p(70f, 50f)); at(450)
        assertEquals(listOf("click1 x1", "down1", "move", "up1"), events)
    }

    @Test fun cancelDuringDragReleasesButton() {
        at(0, p(50f, 50f)); at(60); at(140, p(50f, 50f)); at(160, p(70f, 50f)); g.cancel()
        assertEquals("up1", events.last())
    }

    @Test fun twoFingerMoveScrollsAndTwoFingerTapRightClicks() {
        at(0, p(40f, 40f), p(80f, 40f, 2)); at(16, p(40f, 60f), p(80f, 60f, 2)); at(32, p(40f, 80f), p(80f, 80f, 2)); at(48)
        assertEquals(listOf("scroll"), events)
        events.clear()
        at(1000, p(40f, 40f)); at(1010, p(40f, 40f), p(80f, 40f, 2)); at(1100, p(40f, 40f)); at(1120)
        assertEquals(listOf("click2 x1"), events)
    }

    @Test fun accelerationIsMonotonicAndPrecisionKept() {
        val a = PointerAcceleration()
        assertTrue(a.gainFor(0.01f) < a.gainFor(0.5f))
        assertTrue(a.gainFor(0.5f) < a.gainFor(2f))
        assertEquals(a.gainFor(5f), a.gainFor(50f), 0.001f)
    }
}
