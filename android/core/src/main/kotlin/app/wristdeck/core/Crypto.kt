package app.wristdeck.core

import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Thin wrappers over the platform crypto providers (JCA on the JVM, Conscrypt on Android).
 * Nothing here implements a primitive by hand except HKDF, which is the two-line RFC 5869
 * construction over the platform HMAC.
 *
 * Primitives: X25519 (RFC 7748), HKDF-SHA256 (RFC 5869), HMAC-SHA256, AES-256-GCM.
 * The Mac side uses CryptoKit's equivalents (Curve25519.KeyAgreement, HKDF<SHA256>, AES.GCM).
 */
object Crypto {
    private val random = SecureRandom()

    // DER prefixes that wrap a raw 32-byte X25519 key as SubjectPublicKeyInfo / PKCS#8.
    private val X25519_SPKI_PREFIX = hex("302a300506032b656e032100")
    private val X25519_PKCS8_PREFIX = hex("302e020100300506032b656e04220420")

    fun randomBytes(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    class X25519KeyPair internal constructor(internal val private: PrivateKey, val publicRaw: ByteArray)

    private fun keyFactory(): KeyFactory =
        runCatching { KeyFactory.getInstance("X25519") }.getOrElse { KeyFactory.getInstance("XDH") }

    fun generateX25519(): X25519KeyPair {
        val kpg = runCatching { KeyPairGenerator.getInstance("X25519") }
            .getOrElse { KeyPairGenerator.getInstance("XDH") }
        val kp: KeyPair = kpg.generateKeyPair()
        return X25519KeyPair(kp.private, rawPublic(kp.public.encoded))
    }

    /** Deterministic key pair from a raw scalar. Used by test vectors only. */
    fun x25519FromPrivate(raw: ByteArray): X25519KeyPair {
        require(raw.size == 32)
        val priv = keyFactory().generatePrivate(PKCS8EncodedKeySpec(X25519_PKCS8_PREFIX + raw))
        // Derive the public key by agreeing with the base point u=9.
        val basePoint = ByteArray(32).also { it[0] = 9 }
        val pub = agree(X25519KeyPair(priv, ByteArray(32)), basePoint)
        return X25519KeyPair(priv, pub)
    }

    private fun rawPublic(encoded: ByteArray): ByteArray {
        require(encoded.size == 44) { "unexpected X25519 public key encoding" }
        return encoded.copyOfRange(12, 44)
    }

    fun agree(own: X25519KeyPair, peerPublicRaw: ByteArray): ByteArray {
        require(peerPublicRaw.size == 32)
        val peer = keyFactory().generatePublic(X509EncodedKeySpec(X25519_SPKI_PREFIX + peerPublicRaw))
        val ka = runCatching { KeyAgreement.getInstance("X25519") }
            .getOrElse { KeyAgreement.getInstance("XDH") }
        ka.init(own.private)
        ka.doPhase(peer, true)
        val secret = ka.generateSecret()
        // Reject the all-zero output produced by low-order peer points.
        if (secret.all { it == 0.toByte() }) throw SecurityException("invalid peer key")
        return secret
    }

    fun sha256(vararg parts: ByteArray): ByteArray {
        val md = MessageDigest.getInstance("SHA-256")
        parts.forEach { md.update(it) }
        return md.digest()
    }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { mac.update(it) }
        return mac.doFinal()
    }

    /** RFC 5869 HKDF-SHA256. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: String, length: Int): ByteArray =
        hkdf(ikm, salt, info.toByteArray(Charsets.UTF_8), length)

    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int): ByteArray {
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = ByteArray(length)
        var t = ByteArray(0)
        var pos = 0
        var counter = 1
        while (pos < length) {
            t = hmac(prk, t, info, byteArrayOf(counter.toByte()))
            val n = minOf(t.size, length - pos)
            System.arraycopy(t, 0, out, pos, n)
            pos += n
            counter++
        }
        return out
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray): Boolean = MessageDigest.isEqual(a, b)

    fun hex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

/**
 * One direction of an AES-256-GCM record stream. The nonce is 4 zero bytes followed by a
 * 64-bit big-endian record counter, so every record in a session has a unique nonce and a
 * replayed, reordered or dropped record fails authentication. Each session derives fresh
 * keys, so records from an earlier connection can never be replayed into a new one.
 */
class RecordCipher(key: ByteArray, private val encrypt: Boolean) {
    private val keySpec = SecretKeySpec(key, "AES")
    private val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    private val iv = ByteArray(12)
    var counter: Long = 0
        private set

    init {
        require(key.size == 32)
    }

    fun process(input: ByteArray): ByteArray {
        if (counter == Long.MAX_VALUE) throw SecurityException("record counter exhausted")
        val c = counter++
        for (i in 0 until 8) iv[4 + i] = (c ushr (56 - 8 * i)).toByte()
        cipher.init(if (encrypt) Cipher.ENCRYPT_MODE else Cipher.DECRYPT_MODE, keySpec, GCMParameterSpec(128, iv))
        return try {
            cipher.doFinal(input)
        } catch (e: javax.crypto.AEADBadTagException) {
            throw SecurityException("record authentication failed", e)
        }
    }
}
