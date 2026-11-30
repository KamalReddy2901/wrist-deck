package app.wristdeck.link

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import app.wristdeck.core.Diagnostics
import app.wristdeck.core.InputTransport
import app.wristdeck.core.LinkListener
import app.wristdeck.core.LinkState
import app.wristdeck.core.LinkStatus
import app.wristdeck.core.Proto
import java.util.concurrent.Executors
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Option A: the watch itself is a standard Bluetooth keyboard + mouse (HID Device profile).
 * If the Galaxy Watch firmware exposes this profile, the Mac needs no companion app at all.
 *
 * This is deliberately a feasibility build. Every step logs to logcat (tag WristDeckHID) and to
 * [log] so the HID Lab screen and `adb logcat` show exactly where it stops on real hardware:
 * profile proxy → app registration → Mac pairs/connects → reports accepted.
 */
@SuppressLint("MissingPermission") // permissions are requested by the HID Lab screen first
class BluetoothHidTransport(private val context: Context) : InputTransport {
    override val diagnostics = Diagnostics()
    @Volatile override var status = LinkStatus(LinkState.IDLE); private set
    @Volatile override var listener: LinkListener? = null

    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log
    private val _bonded = MutableStateFlow<List<BluetoothDevice>>(emptyList())
    val bonded: StateFlow<List<BluetoothDevice>> = _bonded

    private val main = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val adapter: BluetoothAdapter? = context.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    @Volatile private var registered = false
    private var started = false

    private var buttons = 0
    private var fx = 0f; private var fy = 0f
    private var fwheel = 0f; private var fpan = 0f

    private fun note(s: String) {
        Log.i(TAG, s)
        _log.value = (_log.value + s).takeLast(40)
    }

    private fun publish(s: LinkStatus) { status = s; listener?.onStatus(s) }

    override fun start() {
        if (started) return
        started = true
        val a = adapter
        if (a == null) { note("No Bluetooth adapter"); publish(LinkStatus(LinkState.UNSUPPORTED, detail = "No Bluetooth")); return }
        note("Adapter on=${a.isEnabled} name=${runCatching { a.name }.getOrNull()}")
        publish(LinkStatus(LinkState.CONNECTING, detail = "Opening HID profile"))
        val ok = a.getProfileProxy(context, object : BluetoothProfile.ServiceListener {
            override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
                note("HID Device profile proxy connected")
                hid = proxy as BluetoothHidDevice
                register()
            }
            override fun onServiceDisconnected(profile: Int) {
                note("HID Device profile proxy disconnected")
                hid = null; registered = false
                publish(LinkStatus(LinkState.UNSUPPORTED, detail = "HID service went away"))
            }
        }, BluetoothProfile.HID_DEVICE)
        note("getProfileProxy(HID_DEVICE) returned $ok")
        if (!ok) { publish(LinkStatus(LinkState.UNSUPPORTED, detail = "HID Device profile not offered")); return }
        main.postDelayed({
            if (hid == null) {
                note("No profile proxy after 4 s: this firmware likely has HID Device disabled")
                publish(LinkStatus(LinkState.UNSUPPORTED, detail = "HID profile did not start"))
            }
        }, 4000)
    }

    private fun register() {
        val h = hid ?: return
        val sdp = BluetoothHidDeviceAppSdpSettings(
            "Wrist Deck", "Wireless keyboard and trackpad", "Wrist Deck",
            BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR,
        )
        val ok = h.registerApp(sdp, null, null, executor, object : BluetoothHidDevice.Callback() {
            override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, reg: Boolean) {
                registered = reg
                note("onAppStatusChanged registered=$reg plugged=${pluggedDevice?.name}")
                if (!reg) { publish(LinkStatus(LinkState.UNSUPPORTED, detail = "HID registration refused")); return }
                refreshBonded()
                if (pluggedDevice != null) h.connect(pluggedDevice)
                else publish(LinkStatus(LinkState.CONNECTING, detail = "Pair from Mac Bluetooth settings"))
            }
            override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
                note("connection ${device.name}: ${stateName(state)}")
                when (state) {
                    BluetoothProfile.STATE_CONNECTED -> { host = device; publish(LinkStatus(LinkState.CONNECTED, device.name ?: "Computer")) }
                    BluetoothProfile.STATE_DISCONNECTED -> if (host == device) {
                        host = null; buttons = 0
                        publish(LinkStatus(LinkState.CONNECTING, detail = "Waiting for computer"))
                    }
                }
            }
            override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
                note("host GET_REPORT id=$id")
                h.replyReport(device, type, id, if (id.toInt() == ID_KEYBOARD) ByteArray(8) else ByteArray(5))
            }
            override fun onSetProtocol(device: BluetoothDevice, protocol: Byte) { note("host SET_PROTOCOL $protocol") }
            override fun onInterruptData(device: BluetoothDevice, reportId: Byte, data: ByteArray) {}
        })
        note("registerApp returned $ok")
        if (!ok) publish(LinkStatus(LinkState.UNSUPPORTED, detail = "registerApp failed"))
    }

    fun refreshBonded() {
        _bonded.value = runCatching { adapter?.bondedDevices?.toList().orEmpty() }.getOrDefault(emptyList())
    }

    /** Connect to a computer that has already paired with the watch. */
    fun connectTo(device: BluetoothDevice) {
        val ok = hid?.connect(device)
        note("connect(${device.name}) returned $ok")
    }

    override fun stop() {
        if (!started) return
        started = false
        releaseAll()
        hid?.let { h ->
            host?.let { runCatching { h.disconnect(it) } }
            if (registered) runCatching { h.unregisterApp() }
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, h)
        }
        hid = null; host = null; registered = false
        publish(LinkStatus(LinkState.IDLE))
    }

    private fun send(id: Int, data: ByteArray): Boolean {
        val h = hid ?: return false
        val d = host ?: return false
        val t0 = System.nanoTime()
        val ok = h.sendReport(d, id, data)
        diagnostics.dispatch.record((System.nanoTime() - t0) / 1000)
        if (!ok) note("sendReport($id) failed")
        return ok
    }

    private fun usage(key: Int) = when (key) {
        Proto.KEY_LEFT -> 0x50
        Proto.KEY_RIGHT -> 0x4F
        Proto.KEY_SPACE -> 0x2C
        else -> 0
    }

    override fun keyTap(key: Int): Boolean {
        val u = usage(key)
        if (u == 0) return false
        val down = send(ID_KEYBOARD, byteArrayOf(0, 0, u.toByte(), 0, 0, 0, 0, 0))
        val up = send(ID_KEYBOARD, ByteArray(8)) // always release, even if the press failed
        return down && up
    }

    private fun mouse(dx: Int, dy: Int, wheel: Int = 0, pan: Int = 0) =
        send(ID_MOUSE, byteArrayOf(buttons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte(), pan.toByte()))

    override fun move(dx: Float, dy: Float) {
        if (host == null) return
        // HID mouse deltas are int8; keep the fraction and split large moves.
        fx += dx; fy += dy
        var ix = fx.toInt(); var iy = fy.toInt()
        fx -= ix; fy -= iy
        while (ix != 0 || iy != 0) {
            val sx = ix.coerceIn(-127, 127); val sy = iy.coerceIn(-127, 127)
            mouse(sx, sy)
            ix -= sx; iy -= sy
        }
    }

    override fun scroll(dx: Float, dy: Float) {
        if (host == null) return
        // Wheel units are detents, not pixels: roughly one detent per 12 px.
        fwheel += dy / 12f; fpan += -dx / 12f
        val w = fwheel.toInt(); val p = fpan.toInt()
        fwheel -= w; fpan -= p
        if (w != 0 || p != 0) mouse(0, 0, w.coerceIn(-127, 127), p.coerceIn(-127, 127))
    }

    private fun bit(button: Int) = if (button == Proto.BUTTON_RIGHT) 2 else 1

    override fun click(button: Int, clicks: Int): Boolean {
        // The computer measures double-click timing itself, so each tap is one down/up.
        buttons = buttons or bit(button)
        val a = mouse(0, 0)
        buttons = buttons and bit(button).inv()
        val b = mouse(0, 0)
        return a && b
    }

    override fun buttonDown(button: Int, clicks: Int): Boolean { buttons = buttons or bit(button); return mouse(0, 0) }
    override fun buttonUp(button: Int, clicks: Int): Boolean { buttons = buttons and bit(button).inv(); return mouse(0, 0) }

    override fun releaseAll() {
        buttons = 0
        send(ID_KEYBOARD, ByteArray(8))
        mouse(0, 0)
    }

    private fun stateName(s: Int) = when (s) {
        BluetoothProfile.STATE_CONNECTED -> "connected"
        BluetoothProfile.STATE_CONNECTING -> "connecting"
        BluetoothProfile.STATE_DISCONNECTING -> "disconnecting"
        else -> "disconnected"
    }

    companion object {
        const val TAG = "WristDeckHID"
        const val ID_KEYBOARD = 1
        const val ID_MOUSE = 2

        private fun bytes(vararg v: Int) = ByteArray(v.size) { v[it].toByte() }

        /** Boot-style keyboard (report 1) + 3-button mouse with wheel and AC Pan (report 2). */
        val DESCRIPTOR = bytes(
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, ID_KEYBOARD,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, ID_MOUSE,
            0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
            0x05, 0x0C, 0x0A, 0x38, 0x02, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x01, 0x81, 0x06,
            0xC0, 0xC0,
        )
    }
}
