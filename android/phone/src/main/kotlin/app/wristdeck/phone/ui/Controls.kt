package app.wristdeck.phone.ui

import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.wristdeck.core.GestureSink
import app.wristdeck.core.PointerAcceleration
import app.wristdeck.core.Proto
import app.wristdeck.core.TrackpadGestures
import app.wristdeck.design.Chevron
import app.wristdeck.design.Label
import app.wristdeck.design.Palette
import app.wristdeck.design.PlayPauseGlyph
import app.wristdeck.design.PressButton
import app.wristdeck.link.LinkController
import app.wristdeck.phone.MainActivity

@Composable
private fun KeepScreenOn(on: Boolean) {
    val activity = LocalActivity.current ?: return
    DisposableEffect(on) {
        if (on) activity.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/** Low-latency Wi-Fi only while a control screen is visible. */
@Composable
private fun LowLatencyWifi(links: LinkController) {
    DisposableEffect(Unit) {
        links.wifi.setLowLatency(true)
        onDispose { links.wifi.setLowLatency(false) }
    }
}

@Composable
fun RemoteScreen(links: LinkController, onBack: () -> Unit) {
    val status by links.status.collectAsState()
    val prefs by links.settings.prefs.collectAsState()
    KeepScreenOn(prefs.keepAwake)
    LowLatencyWifi(links)

    fun send(key: Int) {
        val ok = links.transport.keyTap(key) // input first, haptic after
        if (ok) links.haptics.press() else links.haptics.fail()
    }

    val activity = LocalActivity.current as? MainActivity
    DisposableEffect(activity, prefs.volumeKeys) {
        if (prefs.volumeKeys) activity?.volumeKeys = { up -> send(if (up) Proto.KEY_RIGHT else Proto.KEY_LEFT) }
        onDispose { activity?.volumeKeys = null }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(status, onBack)
        Column(Modifier.weight(1f).padding(horizontal = Phone.Gutter, vertical = 12.dp)) {
            // Big halves: previous / next. Fire on touch-down, invert while held.
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val shape = RoundedCornerShape(32.dp)
                PressButton(Modifier.weight(1f).fillMaxHeight(), shape, Palette.Surface, Palette.Text, onPress = { send(Proto.KEY_LEFT) }) { p ->
                    Chevron(left = true, color = if (p) Color.Black else Palette.Text, size = 64.dp)
                }
                PressButton(Modifier.weight(1f).fillMaxHeight(), shape, Palette.Surface, Palette.Text, onPress = { send(Proto.KEY_RIGHT) }) { p ->
                    Chevron(left = false, color = if (p) Color.Black else Palette.Text, size = 64.dp)
                }
            }
            Spacer(Modifier.height(12.dp))
            PressButton(Modifier.fillMaxWidth().height(112.dp), RoundedCornerShape(50), Palette.Text, Palette.InvertPressed, onPress = { send(Proto.KEY_SPACE) }) {
                PlayPauseGlyph(Color.Black, 34.dp)
            }
            Spacer(Modifier.height(16.dp))
            Label(if (prefs.volumeKeys) "Volume keys change slides" else "Space plays and pauses", size = 10.sp, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun TrackpadScreen(links: LinkController, onBack: () -> Unit) {
    val status by links.status.collectAsState()
    val prefs by links.settings.prefs.collectAsState()
    val prefsNow by rememberUpdatedState(prefs)
    LowLatencyWifi(links)
    val density = LocalDensity.current.density
    var dragging by remember { mutableStateOf(false) }

    val accel = remember { PointerAcceleration() }
    accel.sensitivity = prefs.sensitivity
    accel.acceleration = prefs.acceleration

    val gestures = remember {
        val out = FloatArray(2)
        TrackpadGestures(object : GestureSink {
            override fun move(dxDp: Float, dyDp: Float, dtMs: Float) {
                accel.apply(dxDp, dyDp, dtMs, out)
                links.transport.move(out[0], out[1])
            }
            override fun scroll(dxDp: Float, dyDp: Float) {
                // Natural scrolling: content follows the fingers. CGEvent wheel: +y scrolls up.
                val g = 3.0f * prefsNow.scrollSpeed * if (prefsNow.reverseScroll) -1 else 1
                links.transport.scroll(dxDp * g, dyDp * g)
            }
            override fun click(button: Int, clicks: Int) { links.transport.click(button, clicks) }
            override fun buttonDown(button: Int, clicks: Int) { links.transport.buttonDown(button, clicks) }
            override fun buttonUp(button: Int, clicks: Int) { links.transport.buttonUp(button, clicks) }
            override fun feedback(kind: GestureSink.Feedback) {
                when (kind) {
                    GestureSink.Feedback.CLICK -> {}
                    GestureSink.Feedback.RIGHT_CLICK -> links.haptics.strong()
                    GestureSink.Feedback.DRAG_START -> { dragging = true; links.haptics.press() }
                    GestureSink.Feedback.DRAG_END -> dragging = false
                }
            }
        })
    }
    DisposableEffect(Unit) { onDispose { gestures.cancel(); dragging = false } }

    Column(Modifier.fillMaxSize()) {
        TopBar(status, onBack)
        val shape = RoundedCornerShape(28.dp)
        Box(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp)
                .clip(shape)
                // Hairline outline; lights to full white while a drag is held (the Glyph cue).
                .border(1.dp, if (dragging) Palette.Text else Palette.Hairline, shape)
                // Keep edge swipes for Back from stealing strokes that start near the sides.
                .systemGestureExclusion()
                .pointerInput(Unit) {
                    awaitPointerEventScope {
                        val list = ArrayList<TrackpadGestures.Pointer>(3)
                        try {
                            while (true) {
                                val d = gestures.deadline
                                val ev = if (d != null) {
                                    val wait = d - SystemClock.uptimeMillis()
                                    if (wait <= 0) null else withTimeoutOrNull(wait) { awaitPointerEvent(PointerEventPass.Initial) }
                                } else awaitPointerEvent(PointerEventPass.Initial)
                                if (ev == null) { gestures.onTimeout(SystemClock.uptimeMillis()); continue }
                                list.clear()
                                var t = 0L
                                for (c in ev.changes) {
                                    t = maxOf(t, c.uptimeMillis)
                                    if (c.pressed) list += TrackpadGestures.Pointer(c.id.value, c.position.x / density, c.position.y / density)
                                    c.consume()
                                }
                                gestures.onPointers(list, t)
                                links.transport.diagnostics.inputProcessing.record((SystemClock.uptimeMillis() - t) * 1000)
                            }
                        } finally {
                            gestures.cancel()
                        }
                    }
                },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Label("Tap to click · two fingers to scroll", size = 10.sp, modifier = Modifier.padding(bottom = 16.dp))
        }
        Spacer(Modifier.height(12.dp))
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(64.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HoldButton("Left", Modifier.weight(1f).fillMaxHeight(),
                onDown = { links.transport.buttonDown(Proto.BUTTON_LEFT, 1) },
                onUp = { links.transport.buttonUp(Proto.BUTTON_LEFT, 1) })
            HoldButton("Right", Modifier.weight(1f).fillMaxHeight(),
                onDown = { links.transport.buttonDown(Proto.BUTTON_RIGHT, 1); links.haptics.tick() },
                onUp = { links.transport.buttonUp(Proto.BUTTON_RIGHT, 1) })
        }
        Spacer(Modifier.height(12.dp))
    }
}
