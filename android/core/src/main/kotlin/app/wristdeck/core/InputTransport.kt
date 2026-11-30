package app.wristdeck.core

enum class LinkState { IDLE, CONNECTING, CONNECTED, NEEDS_PAIRING, UNSUPPORTED }

data class LinkStatus(
    val state: LinkState,
    val peerName: String? = null,
    /** Short human-readable reason, e.g. "Mac not found" or "Accessibility off on Mac". */
    val detail: String? = null,
    val flags: Int = 0,
) {
    val connected get() = state == LinkState.CONNECTED
}

fun interface LinkListener {
    fun onStatus(status: LinkStatus)
}

/**
 * What the UI talks to. Implemented by [TcpTransport] (Mac companion over Wi-Fi) and by the
 * watch's BluetoothHidTransport (the watch as a standard Bluetooth keyboard and mouse).
 * The UI never knows which one is active, so transports can be swapped without UI changes.
 *
 * All calls are cheap and non-blocking; they may be called from the main thread.
 * Discrete calls return false when nothing was sent (not connected), so the UI can give an
 * error haptic instead of a confirmation.
 */
interface InputTransport {
    fun start()
    fun stop()
    val status: LinkStatus
    var listener: LinkListener?
    val diagnostics: Diagnostics

    fun keyTap(key: Int): Boolean
    /** Relative pointer motion in Mac points (fractions are preserved, not rounded away). */
    fun move(dx: Float, dy: Float)
    /** Scroll in pixels, CGEvent sign convention: positive dy scrolls up, positive dx scrolls left. */
    fun scroll(dx: Float, dy: Float)
    fun click(button: Int, clicks: Int): Boolean
    fun buttonDown(button: Int, clicks: Int): Boolean
    fun buttonUp(button: Int, clicks: Int): Boolean
    /** Releases every key and button on the receiving side. */
    fun releaseAll()
}
