package app.wristdeck.core

import java.io.DataInputStream
import java.io.IOException
import java.io.OutputStream

/** Credentials the watch keeps after pairing with a Mac. */
data class Pairing(
    val deviceId: ByteArray,   // 16 bytes, this watch
    val macId: ByteArray,      // 16 bytes, the Mac
    val macName: String,
    val ltk: ByteArray,        // 32-byte long-term key
)

class HandshakeRejected(val code: Int) : IOException("rejected by Mac (code $code)")

/** Key derivations shared by both roles. Must match mac/Sources/WristDeckCore/Handshake.swift. */
object Kdf {
    fun commit(pub: ByteArray, nonce: ByteArray) = Crypto.sha256(Proto.LABEL_COMMIT, pub, nonce)

    class PairKeys(val sas: String, val ltk: ByteArray, val confirm: ByteArray)

    fun pairKeys(shared: ByteArray, transcriptHash: ByteArray): PairKeys {
        val s = Crypto.hkdf(shared, transcriptHash, Proto.INFO_SAS, 4)
        val n = Proto.getInt(s, 0).toLong() and 0xffffffffL
        val sas = "%06d".format(n % 1_000_000)
        return PairKeys(
            sas = sas,
            ltk = Crypto.hkdf(shared, transcriptHash, Proto.INFO_LTK, 32),
            confirm = Crypto.hkdf(shared, transcriptHash, Proto.INFO_CONFIRM, 32),
        )
    }

    class SessionKeys(val watchToMac: ByteArray, val macToWatch: ByteArray)

    fun sessionKeys(ltk: ByteArray, ephemeralShared: ByteArray, transcriptHash: ByteArray): SessionKeys {
        val okm = Crypto.hkdf(ltk + ephemeralShared, transcriptHash, Proto.INFO_SESSION, 64)
        return SessionKeys(okm.copyOfRange(0, 32), okm.copyOfRange(32, 64))
    }
}

/** Watch-side handshakes. Both run on a blocking socket thread. */
object ClientHandshake {

    private fun expect(body: ByteArray, type: Int): Reader {
        val r = Reader(body)
        val t = r.u8()
        if (t == Proto.ERROR) throw HandshakeRejected(r.u8())
        if (t != type) throw ProtocolException("expected 0x%02x got 0x%02x".format(type, t))
        return r
    }

    /**
     * Pairing by numeric comparison with a hash commitment (the watch commits to its key before
     * it sees the Mac's, so a man in the middle cannot grind keys to match the 6-digit code).
     * [onCode] is called with the code to show on the watch while the user confirms on the Mac.
     */
    fun pair(
        input: DataInputStream,
        out: OutputStream,
        deviceId: ByteArray,
        watchName: String,
        onCode: (String) -> Unit,
    ): Pairing {
        val kp = Crypto.generateX25519()
        val nonceW = Crypto.randomBytes(16)
        val hello = Writer().u8(Proto.PAIR_HELLO).u8(Proto.VERSION).bytes(deviceId).string(watchName)
            .bytes(Kdf.commit(kp.publicRaw, nonceW)).build()
        Records.write(out, hello)

        val keyMsg = Records.read(input)
        val r = expect(keyMsg, Proto.PAIR_KEY)
        if (r.u8() != Proto.VERSION) throw HandshakeRejected(Proto.ERR_BAD_VERSION)
        val macId = r.bytes(16)
        val macName = r.string()
        val pubM = r.bytes(32)
        r.bytes(16) // nonceM, bound through the transcript
        r.end()

        val reveal = Writer().u8(Proto.PAIR_REVEAL).bytes(kp.publicRaw).bytes(nonceW).build()
        Records.write(out, reveal)

        val th = Crypto.sha256(hello, keyMsg, reveal)
        val keys = Kdf.pairKeys(Crypto.agree(kp, pubM), th)
        onCode(keys.sas)

        val result = Records.read(input)
        val rr = expect(result, Proto.PAIR_RESULT)
        val status = rr.u8()
        val tag = rr.bytes(32)
        rr.end()
        val expected = Crypto.hmac(keys.confirm, Proto.ROLE_MAC, th, byteArrayOf(status.toByte()))
        if (!Crypto.constantTimeEquals(tag, expected)) throw SecurityException("pairing confirmation failed")
        if (status != 0) throw HandshakeRejected(Proto.ERR_NOT_PAIRING)

        Records.write(out, Writer().u8(Proto.PAIR_DONE).bytes(Crypto.hmac(keys.confirm, Proto.ROLE_WATCH, th)).build())
        return Pairing(deviceId, macId, macName, keys.ltk)
    }

    class Session(val tx: RecordCipher, val rx: RecordCipher)

    /**
     * Mutually authenticated session setup with fresh ephemeral X25519 keys (forward secrecy).
     * One and a half round trips; the Mac then sends an encrypted READY.
     */
    fun session(input: DataInputStream, out: OutputStream, pairing: Pairing): Session {
        val eph = Crypto.generateX25519()
        val hello = Writer().u8(Proto.HELLO).u8(Proto.VERSION).bytes(pairing.deviceId)
            .bytes(eph.publicRaw).bytes(Crypto.randomBytes(16)).build()
        Records.write(out, hello)

        val ack = Records.read(input)
        val r = expect(ack, Proto.HELLO_ACK)
        if (r.u8() != Proto.VERSION) throw HandshakeRejected(Proto.ERR_BAD_VERSION)
        val macId = r.bytes(16)
        val ephM = r.bytes(32)
        r.bytes(16)
        val tagM = r.bytes(32)
        r.end()
        if (!Crypto.constantTimeEquals(macId, pairing.macId)) throw SecurityException("different Mac")

        val ackNoTag = ack.copyOfRange(0, ack.size - 32)
        val th = Crypto.sha256(hello, ackNoTag)
        if (!Crypto.constantTimeEquals(tagM, Crypto.hmac(pairing.ltk, Proto.ROLE_MAC, th))) {
            throw SecurityException("Mac failed authentication")
        }
        Records.write(out, Writer().u8(Proto.AUTH).bytes(Crypto.hmac(pairing.ltk, Proto.ROLE_WATCH, th)).build())

        val keys = Kdf.sessionKeys(pairing.ltk, Crypto.agree(eph, ephM), th)
        return Session(RecordCipher(keys.watchToMac, encrypt = true), RecordCipher(keys.macToWatch, encrypt = false))
    }
}
