package app.wristdeck.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QueueTest {
    @Test fun movesCoalesceButDiscreteEventsKeepOrder() {
        val q = OutboundQueue()
        q.addMove(16, 0); q.addMove(16, 0); q.addMove(16, 16)
        q.offer(Proto.buttonUp(Proto.BUTTON_LEFT, 1))
        q.addMove(1, 1)
        val a = q.take(10)!!.body
        assertEquals(Proto.MOVE, a[0].toInt()); assertEquals(48, Proto.getShort(a, 1)); assertEquals(16, Proto.getShort(a, 3))
        assertEquals(Proto.BUTTON_UP, q.take(10)!!.body[0].toInt())
        assertEquals(Proto.MOVE, q.take(10)!!.body[0].toInt())
        assertNull(q.take(5))
        assertEquals(2, q.coalesced)
    }

    @Test fun hugeDeltaIsSplitNotClipped() {
        val q = OutboundQueue()
        q.addMove(40000, -40000)
        val a = q.take(10)!!.body; val b = q.take(10)!!.body
        assertEquals(40000, Proto.getShort(a, 1) + Proto.getShort(b, 1))
        assertEquals(-40000, Proto.getShort(a, 3) + Proto.getShort(b, 3))
    }

    @Test fun clearDropsEverything() {
        val q = OutboundQueue(); q.offer(Proto.keyTap(1)); q.addMove(5, 5); q.clear(); assertNull(q.take(5))
    }

    @Test fun accumulatorKeepsFractions() {
        val acc = FixedPointAccumulator(); val out = IntArray(2); var sum = 0
        repeat(1000) { acc.add(0.01f, 0f, out); sum += out[0] }
        assertEquals(160.0, sum.toDouble(), 1.0)
        sum = 0
        repeat(1000) { acc.add(-0.01f, 0f, out); sum += out[0] }
        assertEquals(-160.0, sum.toDouble(), 1.0)
    }
}
