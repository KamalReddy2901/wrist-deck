package app.wristdeck.core

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransportTest {
    private val mac = FakeMac()
    private var transport: TcpTransport? = null

    @After fun tearDown() { transport?.stop(); mac.close() }

    private fun pair(): Pairing {
        val codes = mutableListOf<String>()
        val p = TcpTransport.pair(mac.address, Crypto.randomBytes(16), "Test Watch") { codes += it }
        assertEquals("watch and Mac must show the same code", mac.shownCodes.toList(), codes)
        assertEquals(6, codes.single().length)
        waitFor { mac.devices.isNotEmpty() } // the Mac stores the watch after reading PAIR_DONE
        return p
    }

    private fun connect(p: Pairing?): TcpTransport {
        val t = TcpTransport({ p }, { listOf(mac.address) })
        transport = t
        t.start()
        waitFor { t.status.state == LinkState.CONNECTED || t.status.state == LinkState.NEEDS_PAIRING }
        return t
    }

    private fun waitFor(ms: Long = 5000, cond: () -> Boolean) {
        val end = System.currentTimeMillis() + ms
        while (!cond()) {
            if (System.currentTimeMillis() > end) throw AssertionError("timed out")
            Thread.sleep(5)
        }
    }

    @Test fun pairsConnectsAndSendsEveryKeyExactlyOnceInOrder() {
        val t = connect(pair())
        assertTrue(t.status.connected)
        val keys = (0 until 500).map { if (it % 3 == 0) Proto.KEY_SPACE else if (it % 2 == 0) Proto.KEY_LEFT else Proto.KEY_RIGHT }
        keys.forEachIndexed { i, k -> assertTrue(t.keyTap(k)); if (i % 50 == 49) Thread.sleep(2) }
        val got = (0 until 500).map { mac.next()!! }
        assertEquals(keys, got.map { assertEquals(Proto.KEY_TAP, it[0].toInt()); it[1].toInt() })
        assertEquals(null, mac.next(200))
    }

    @Test fun movementSumIsPreservedWhenCoalesced() {
        val t = connect(pair())
        repeat(2000) { t.move(0.3f, -0.15f) } // tiny moves that would vanish if rounded
        t.click(Proto.BUTTON_LEFT, 1)
        var sx = 0; var sy = 0
        while (true) {
            val m = mac.next()!!
            if (m[0].toInt() == Proto.CLICK) break
            assertEquals(Proto.MOVE, m[0].toInt())
            sx += Proto.getShort(m, 1); sy += Proto.getShort(m, 3)
        }
        assertEquals(600f, sx / 16f, 0.1f)
        assertEquals(-300f, sy / 16f, 0.1f)
    }

    @Test fun pingsMeasureRoundTrip() {
        val t = connect(pair())
        waitFor(4000) { t.diagnostics.rtt.total >= 2 }
        assertTrue(t.diagnostics.rtt.summary().p50 < 100_000)
    }

    @Test fun macReleasesHeldButtonWhenLinkDropsAndWatchReconnects() {
        val t = connect(pair())
        assertTrue(t.buttonDown(Proto.BUTTON_LEFT, 1))
        assertNotNull(mac.next())
        mac.dropAllConnections()
        waitFor { mac.releasedOnDisconnect == 1 }
        waitFor { t.diagnostics.connects == 2L && t.status.connected }
        // Nothing from the old session is replayed into the new one.
        assertEquals(null, mac.next(200))
        assertTrue(t.keyTap(Proto.KEY_LEFT))
        val m = mac.next()!!
        assertEquals(Proto.KEY_TAP, m[0].toInt())
        assertEquals(Proto.KEY_LEFT, m[1].toInt())
        assertTrue(t.diagnostics.reconnect.total >= 2)
    }

    @Test fun stopSendsReleaseAll() {
        val t = connect(pair())
        t.buttonDown(Proto.BUTTON_LEFT, 1)
        mac.next()
        t.stop()
        assertEquals(Proto.RELEASE_ALL, mac.next()!![0].toInt())
    }

    @Test fun forgottenWatchIsAskedToPairAgain() {
        val p = pair()
        mac.devices.clear()
        val t = connect(p)
        assertEquals(LinkState.NEEDS_PAIRING, t.status.state)
    }

    @Test fun forgedCredentialsAreRejected() {
        val p = pair()
        val forged = p.copy(ltk = Crypto.randomBytes(32))
        val t = TcpTransport({ forged }, { listOf(mac.address) })
        transport = t
        t.start()
        Thread.sleep(800)
        assertFalse(t.status.connected)
    }

    @Test fun pairingClosedOrDeclinedFails() {
        mac.pairingOpen = false
        try { pair(); throw AssertionError("should fail") } catch (e: HandshakeRejected) { assertEquals(Proto.ERR_NOT_PAIRING, e.code) }
        mac.pairingOpen = true
        mac.approve = false
        try { TcpTransport.pair(mac.address, Crypto.randomBytes(16), "W") {}; throw AssertionError("should fail") } catch (_: HandshakeRejected) { }
        assertTrue(mac.devices.isEmpty())
    }
}
