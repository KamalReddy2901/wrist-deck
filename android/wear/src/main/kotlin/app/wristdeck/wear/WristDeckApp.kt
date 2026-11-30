package app.wristdeck.wear

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import app.wristdeck.core.InputTransport
import app.wristdeck.core.LinkListener
import app.wristdeck.core.LinkState
import app.wristdeck.core.LinkStatus
import app.wristdeck.core.TcpTransport
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

class WristDeckApp : Application() {
    lateinit var links: LinkController
        private set

    override fun onCreate() {
        super.onCreate()
        links = LinkController(this)
    }
}

/**
 * Owns the active transport and its lifecycle. The UI talks only to [transport], an
 * [InputTransport], so the Mac-companion link and the Bluetooth HID link are interchangeable.
 *
 * The link is opened when the app comes to the foreground (so it is already up by the time a
 * control screen opens) and closed 20 s after the app leaves the foreground, to save battery.
 */
class LinkController(private val app: WristDeckApp) {
    val settings = Settings(app)
    val pairing = PairingStore(app)
    val wifi = WifiLink(app)
    val hid by lazy { BluetoothHidTransport(app) }
    val haptics = Haptics(app)

    val tcp = TcpTransport(
        pairingProvider = { pairing.load() },
        endpoints = { pairing.load()?.let { wifi.endpointsFor(it.macId, pairing) }.orEmpty() },
        socketFactory = { wifi.socketFactory },
        onEndpointWorked = { addr ->
            addr.address?.hostAddress?.let { if (it != pairing.lastHost) pairing.lastHost = it }
            if (addr.port != pairing.lastPort) pairing.lastPort = addr.port
        },
        log = { Log.i("WristDeckLink", it) },
    )

    private val main = Handler(Looper.getMainLooper())
    private val _status = MutableStateFlow(LinkStatus(LinkState.IDLE))
    val status: StateFlow<LinkStatus> = _status

    @Volatile var transport: InputTransport = tcp
        private set

    private var foreground = false
    private val stopLater = Runnable { stopNow() }

    init {
        tcp.listener = LinkListener { _status.value = it }
    }

    private fun select(): InputTransport =
        if (settings.prefs.value.transport == TransportMode.BLUETOOTH_HID) hid else tcp

    fun onForeground() {
        foreground = true
        main.removeCallbacks(stopLater)
        startLink()
    }

    fun onBackground() {
        foreground = false
        transport.releaseAll()
        main.removeCallbacks(stopLater)
        main.postDelayed(stopLater, 20_000)
    }

    private fun startLink() {
        val t = select()
        if (t !== transport) { transport.stop(); transport = t }
        t.listener = LinkListener { _status.value = it }
        if (t === tcp) {
            if (!pairing.paired.value) { _status.value = LinkStatus(LinkState.NEEDS_PAIRING, detail = "Pair with your Mac"); return }
            wifi.requestWifi()
        }
        t.start()
        _status.value = t.status
    }

    private fun stopNow() {
        transport.stop()
        wifi.releaseWifi()
    }

    /** User pressed Disconnect, changed transport, paired or forgot. */
    fun restart() {
        transport.stop()
        if (foreground) startLink()
    }

    fun disconnect() {
        transport.stop()
        wifi.releaseWifi()
        _status.value = LinkStatus(LinkState.IDLE, detail = "Disconnected")
    }

    fun forget() {
        tcp.stop()
        pairing.forget()
        _status.value = LinkStatus(LinkState.NEEDS_PAIRING, detail = "Pair with your Mac")
    }
}

/** Short, distinct haptics. Calls are made after the input is already handed to the transport. */
class Haptics(app: Application) {
    private val vibrator: Vibrator? = app.getSystemService(VibratorManager::class.java)?.defaultVibrator
    private val tick = VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
    private val click = VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
    private val heavy = VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
    private val error = VibrationEffect.createWaveform(longArrayOf(0, 30, 60, 30), -1)
    @Volatile var enabled = true

    fun tick() { if (enabled) vibrator?.vibrate(tick) }
    fun press() { if (enabled) vibrator?.vibrate(click) }
    fun strong() { if (enabled) vibrator?.vibrate(heavy) }
    fun fail() { if (enabled) vibrator?.vibrate(error) }
}
