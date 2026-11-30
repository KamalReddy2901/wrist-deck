package app.wristdeck.link

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import app.wristdeck.core.Crypto
import app.wristdeck.core.Pairing
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class TransportMode { MAC_APP, BLUETOOTH_HID }

data class Prefs(
    val sensitivity: Float = 1.0f,
    val acceleration: Float = 1.0f,
    val scrollSpeed: Float = 1.0f,
    val reverseScroll: Boolean = false,
    val keepAwake: Boolean = true,
    val haptics: Boolean = true,
    val bezelSlides: Boolean = false,
    /** Phone only: volume up / down send → / ← while the remote is open. */
    val volumeKeys: Boolean = true,
    val transport: TransportMode = TransportMode.MAC_APP,
)

/** User preferences. Read once into memory; never touched on the input path. */
class Settings(context: Context) {
    private val sp = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _prefs = MutableStateFlow(load())
    val prefs: StateFlow<Prefs> = _prefs

    private fun load() = Prefs(
        sensitivity = sp.getFloat("sensitivity", 1.0f),
        acceleration = sp.getFloat("acceleration", 1.0f),
        scrollSpeed = sp.getFloat("scrollSpeed", 1.0f),
        reverseScroll = sp.getBoolean("reverseScroll", false),
        keepAwake = sp.getBoolean("keepAwake", true),
        haptics = sp.getBoolean("haptics", true),
        bezelSlides = sp.getBoolean("bezelSlides", false),
        volumeKeys = sp.getBoolean("volumeKeys", true),
        transport = runCatching { TransportMode.valueOf(sp.getString("transport", null)!!) }.getOrDefault(TransportMode.MAC_APP),
    )

    fun update(f: (Prefs) -> Prefs) {
        val p = f(_prefs.value)
        _prefs.value = p
        sp.edit()
            .putFloat("sensitivity", p.sensitivity)
            .putFloat("acceleration", p.acceleration)
            .putFloat("scrollSpeed", p.scrollSpeed)
            .putBoolean("reverseScroll", p.reverseScroll)
            .putBoolean("keepAwake", p.keepAwake)
            .putBoolean("haptics", p.haptics)
            .putBoolean("bezelSlides", p.bezelSlides)
            .putBoolean("volumeKeys", p.volumeKeys)
            .putString("transport", p.transport.name)
            .apply()
    }
}

/**
 * Pairing credentials. The 32-byte long-term key is wrapped with an AES-GCM key that lives in
 * the Android Keystore (hardware-backed on Galaxy watches) and never leaves it.
 */
class PairingStore(context: Context) {
    private val sp: SharedPreferences = context.getSharedPreferences("pairing", Context.MODE_PRIVATE)
    private val alias = "wristdeck-pairing"

    val deviceId: ByteArray by lazy {
        sp.getString("deviceId", null)?.let { b64d(it) } ?: Crypto.randomBytes(16).also {
            sp.edit().putString("deviceId", b64(it)).apply()
        }
    }

    @Volatile private var cached: Pairing? = null
    private val _paired = MutableStateFlow(load() != null)
    val paired: StateFlow<Boolean> = _paired

    fun load(): Pairing? {
        cached?.let { return it }
        val macId = sp.getString("macId", null) ?: return null
        val wrapped = sp.getString("ltk", null) ?: return null
        val iv = sp.getString("iv", null) ?: return null
        val ltk = runCatching {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b64d(iv)))
            c.doFinal(b64d(wrapped))
        }.getOrNull() ?: return null
        return Pairing(deviceId, b64d(macId), sp.getString("macName", "Mac")!!, ltk).also { cached = it }
    }

    fun save(p: Pairing) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, key())
        val wrapped = c.doFinal(p.ltk)
        sp.edit()
            .putString("macId", b64(p.macId))
            .putString("macName", p.macName)
            .putString("ltk", b64(wrapped))
            .putString("iv", b64(c.iv))
            .apply()
        cached = p
        _paired.value = true
    }

    fun forget() {
        sp.edit().remove("macId").remove("macName").remove("ltk").remove("iv").remove("host").remove("port").apply()
        cached = null
        _paired.value = false
    }

    var lastHost: String?
        get() = sp.getString("host", null)
        set(v) { sp.edit().putString("host", v).apply() }
    var lastPort: Int
        get() = sp.getInt("port", app.wristdeck.core.Proto.DEFAULT_PORT)
        set(v) { sp.edit().putInt("port", v).apply() }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val kg = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        kg.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return kg.generateKey()
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun b64d(s: String) = Base64.decode(s, Base64.NO_WRAP)
}
