package app.wristdeck.core

import app.wristdeck.core.Crypto.hex
import app.wristdeck.core.Crypto.toHex
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class CryptoTest {
    private val alicePriv = hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a")
    private val bobPriv = hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb")

    @Test fun x25519MatchesRfc7748() {
        val a = Crypto.x25519FromPrivate(alicePriv)
        val b = Crypto.x25519FromPrivate(bobPriv)
        assertEquals("8520f0098930a754748b7ddcb43ef75a0dbf3a0d26381af4eba4a98eaa9b4e6a", a.publicRaw.toHex())
        assertEquals("de9edb7d7b7dc1b4d35b61c2ece435373f8343c85b78674dadfc7e146f882b4f", b.publicRaw.toHex())
        assertEquals("4a5d9d5ba4ce2de1728e3bf480350f25e07e21c947d19e3376f09b3c1e161742", Crypto.agree(a, b.publicRaw).toHex())
    }

    @Test fun lowOrderPeerKeyRejected() {
        val a = Crypto.generateX25519()
        assertThrows(Exception::class.java) { Crypto.agree(a, ByteArray(32)) }
    }

    @Test fun hkdfMatchesRfc5869Case1() {
        val okm = Crypto.hkdf(ByteArray(22) { 0x0b }, hex("000102030405060708090a0b0c"), hex("f0f1f2f3f4f5f6f7f8f9"), 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", okm.toHex())
    }

    @Test fun recordCipherRoundTripAndReplayFails() {
        val key = Crypto.randomBytes(32)
        val tx = RecordCipher(key, true)
        val rx = RecordCipher(key, false)
        val c0 = tx.process(Proto.keyTap(Proto.KEY_RIGHT))
        val c1 = tx.process(Proto.keyTap(Proto.KEY_LEFT))
        assertArrayEquals(Proto.keyTap(Proto.KEY_RIGHT), rx.process(c0))
        // Replaying record 0 where record 1 is expected must fail.
        assertThrows(SecurityException::class.java) { rx.process(c0) }
        val rx2 = RecordCipher(key, false)
        rx2.process(c0)
        assertArrayEquals(Proto.keyTap(Proto.KEY_LEFT), rx2.process(c1))
        // Tampering fails.
        val tampered = c0.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertThrows(SecurityException::class.java) { RecordCipher(key, false).process(tampered) }
    }

    /**
     * Cross-implementation vectors. mac/Tests/WristDeckCoreTests/VectorTests.swift asserts the
     * same hex strings, so the Kotlin and Swift implementations are pinned to each other.
     */
    @Test fun protocolVectors() {
        val v = Vectors.compute()
        val expected = mapOf(
            "pairTranscript" to "cbec85e5eeb2bc79d36d74c10a8c630bfc167dbb7158a2e0cfa206cd1704a9fe",
            "sas" to "800303",
            "ltk" to "1389ba8d086b888f172e2c0c8749a95dceae31ff8f384592fd6379e62bff2ebf",
            "confirm" to "2160d816680ee1bb392a0d60abdea0cb339750d29029937de10d1f816ef28ed5",
            "sessionTranscript" to "b84efd9675dae4e009af7b49813fc04462733c51e20218a2032840d69cb8b816",
            "tagMac" to "250ff3b5d0d97e14254193ce116cce5e4f8ffb5a6ab69539da604f9b9a2c5ddd",
            "tagWatch" to "026c9fd500a420ca60494d468214280a9821bb7d4b2d988392565db33d354e93",
            "watchToMac" to "52622f366bc68479caae706580194ecd559c4350ed3b3aae0dc2461791f992bb",
            "macToWatch" to "82d56fe2d79042d1dba78f208ff2017a7d6b44d37951b08960544918d86c6d20",
            "firstRecord" to "cd0c78b97868551eca726d2dd5b561ec1ff4",
        )
        if (System.getenv("PRINT_VECTORS") != null) v.forEach { (k, x) -> println("VECTOR $k=$x") }
        expected.forEach { (k, x) -> assertEquals(k, x, v[k]) }
        assertEquals(expected.keys, v.keys)
    }
}

object Vectors {
    fun compute(): Map<String, String> {
        val watch = Crypto.x25519FromPrivate(hex("77076d0a7318a57d3c16c17251b26645df4c2f87ebc0992ab177fba51db92c2a"))
        val mac = Crypto.x25519FromPrivate(hex("5dab087e624a8a4b79e17f8b83800ee66f3bb1292618b6fd1c2f8b27ff88e0eb"))
        val deviceId = ByteArray(16) { 0xd0.toByte() }
        val macId = ByteArray(16) { 0xe0.toByte() }
        val nonceW = ByteArray(16) { 0xa0.toByte() }
        val nonceM = ByteArray(16) { 0xb0.toByte() }

        // Pairing
        val pairHello = Writer().u8(Proto.PAIR_HELLO).u8(1).bytes(deviceId).string("Galaxy Watch7")
            .bytes(Kdf.commit(watch.publicRaw, nonceW)).build()
        val pairKey = Writer().u8(Proto.PAIR_KEY).u8(1).bytes(macId).string("MacBook").bytes(mac.publicRaw).bytes(nonceM).build()
        val reveal = Writer().u8(Proto.PAIR_REVEAL).bytes(watch.publicRaw).bytes(nonceW).build()
        val pth = Crypto.sha256(pairHello, pairKey, reveal)
        val pk = Kdf.pairKeys(Crypto.agree(watch, mac.publicRaw), pth)

        // Session (reusing the same scalars as ephemeral keys keeps the vector small)
        val ltk = pk.ltk
        val hello = Writer().u8(Proto.HELLO).u8(1).bytes(deviceId).bytes(watch.publicRaw).bytes(nonceW).build()
        val ackNoTag = Writer().u8(Proto.HELLO_ACK).u8(1).bytes(macId).bytes(mac.publicRaw).bytes(nonceM).build()
        val th = Crypto.sha256(hello, ackNoTag)
        val keys = Kdf.sessionKeys(ltk, Crypto.agree(watch, mac.publicRaw), th)
        val rec0 = RecordCipher(keys.watchToMac, true).process(Proto.keyTap(Proto.KEY_RIGHT))
        return linkedMapOf(
            "pairTranscript" to pth.toHex(),
            "sas" to pk.sas,
            "ltk" to pk.ltk.toHex(),
            "confirm" to pk.confirm.toHex(),
            "sessionTranscript" to th.toHex(),
            "tagMac" to Crypto.hmac(ltk, Proto.ROLE_MAC, th).toHex(),
            "tagWatch" to Crypto.hmac(ltk, Proto.ROLE_WATCH, th).toHex(),
            "watchToMac" to keys.watchToMac.toHex(),
            "macToWatch" to keys.macToWatch.toHex(),
            "firstRecord" to rec0.toHex(),
        )
    }
}
