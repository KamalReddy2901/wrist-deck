package app.wristdeck.wear.ui

import android.app.Activity
import android.os.SystemClock
import android.view.WindowManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.times
import app.wristdeck.core.GestureSink
import app.wristdeck.core.PointerAcceleration
import app.wristdeck.core.Proto
import app.wristdeck.core.TrackpadGestures
import app.wristdeck.wear.LinkController
import kotlin.math.abs

@Composable
private fun KeepScreenOn(on: Boolean) {
    val activity = androidx.activity.compose.LocalActivity.current ?: return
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
fun RemoteScreen(links: LinkController, onExit: () -> Unit) {
    val status by links.status.collectAsState()
    val prefs by links.settings.prefs.collectAsState()
    KeepScreenOn(prefs.keepAwake)
    LowLatencyWifi(links)

    fun send(key: Int) {
        val ok = links.transport.keyTap(key) // input first, haptic after
        if (ok) links.haptics.press() else links.haptics.fail()
    }

    val focus = remember { FocusRequester() }
    var bezelAcc by remember { mutableStateOf(0f) }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .onRotaryScrollEvent {
                if (prefs.bezelSlides) {
                    bezelAcc += it.verticalScrollPixels
                    if (abs(bezelAcc) > 60f) { send(if (bezelAcc > 0) Proto.KEY_RIGHT else Proto.KEY_LEFT); bezelAcc = 0f }
                }
                true
            }
            .focusRequester(focus).focusable(),
        contentAlignment = Alignment.Center,
    ) {
        // Scale to the actual round display (40 mm ≈ 216 dp, 44 mm ≈ 240 dp).
        val u = minOf(maxWidth, maxHeight) / 220f
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StatusChip(status, onLongPress = onExit)
            Spacer(Modifier.height(8 * u))
            Row(horizontalArrangement = Arrangement.spacedBy(8 * u)) {
                val shape = RoundedCornerShape(28 * u)
                PressButton(Modifier.width(86 * u).height(96 * u), shape, Palette.Surface, Palette.SurfacePressed, onPress = { send(Proto.KEY_LEFT) }) { p ->
                    Chevron(left = true, color = if (p) Palette.Accent else Palette.Text, size = 44 * u)
                }
                PressButton(Modifier.width(86 * u).height(96 * u), shape, Palette.Surface, Palette.SurfacePressed, onPress = { send(Proto.KEY_RIGHT) }) { p ->
                    Chevron(left = false, color = if (p) Palette.Accent else Palette.Text, size = 44 * u)
                }
            }
            Spacer(Modifier.height(8 * u))
            PressButton(Modifier.width(140 * u).height(50 * u), RoundedCornerShape(50), Palette.Accent, Palette.AccentPressed, onPress = { send(Proto.KEY_SPACE) }) {
                PlayPauseGlyph(Color.Black, 26 * u)
            }
            Spacer(Modifier.height(14 * u))
        }
    }
}

@Composable
fun TrackpadScreen(links: LinkController, onExit: () -> Unit) {
    val status by links.status.collectAsState()
    val prefs by links.settings.prefs.collectAsState()
    val prefsNow by rememberUpdatedState(prefs)
    LowLatencyWifi(links)
    val density = LocalDensity.current.density
    val exit by rememberUpdatedState(onExit)
    fun exitNow() = exit()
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
                    GestureSink.Feedback.CLICK -> links.haptics.tick()
                    GestureSink.Feedback.RIGHT_CLICK -> links.haptics.strong()
                    GestureSink.Feedback.DRAG_START -> { dragging = true; links.haptics.press() }
                    GestureSink.Feedback.DRAG_END -> { dragging = false; links.haptics.tick() }
                }
            }
        })
    }
    DisposableEffect(Unit) { onDispose { gestures.cancel(); dragging = false } }

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier.fillMaxSize()
            .onRotaryScrollEvent {
                // Bezel / crown: clockwise scrolls down.
                val g = 1.2f * prefsNow.scrollSpeed * if (prefsNow.reverseScroll) -1 else 1
                links.transport.scroll(0f, -it.verticalScrollPixels * g)
                true
            }
            .focusRequester(focus).focusable()
            .drawWithCache {
                val step = 14.dp.toPx()
                val r = 1.1.dp.toPx()
                val pts = ArrayList<Offset>()
                val cx = size.width / 2; val cy = size.height / 2
                val rad = minOf(cx, cy) - step
                var y = cy % step
                while (y < size.height) {
                    var x = cx % step
                    while (x < size.width) {
                        val dx = x - cx; val dy = y - cy
                        if (dx * dx + dy * dy < rad * rad) pts += Offset(x, y)
                        x += step
                    }
                    y += step
                }
                onDrawBehind { pts.forEach { drawCircle(Palette.Dot, r, it) } }
            }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    val list = ArrayList<TrackpadGestures.Pointer>(3)
                    // Touches that start on the status chip never reach the trackpad; holding
                    // one there for 600 ms leaves the screen.
                    val chipIds = HashSet<Long>()
                    var chipDeadline = Long.MAX_VALUE
                    val wDp = size.width / density
                    fun inChip(x: Float, y: Float) = y < 36f && abs(x - wDp / 2) < 52f
                    try {
                        while (true) {
                            val d = minOf(gestures.deadline ?: Long.MAX_VALUE, if (chipIds.isEmpty()) Long.MAX_VALUE else chipDeadline)
                            val ev = if (d != Long.MAX_VALUE) {
                                val wait = d - SystemClock.uptimeMillis()
                                if (wait <= 0) null else withTimeoutOrNull(wait) { awaitPointerEvent(PointerEventPass.Initial) }
                            } else awaitPointerEvent(PointerEventPass.Initial)
                            if (ev == null) {
                                val now = SystemClock.uptimeMillis()
                                if (chipIds.isNotEmpty() && now >= chipDeadline) { chipIds.clear(); gestures.cancel(); exitNow(); return@awaitPointerEventScope }
                                gestures.onTimeout(now)
                                continue
                            }
                            list.clear()
                            var t = 0L
                            for (c in ev.changes) {
                                t = maxOf(t, c.uptimeMillis)
                                val x = c.position.x / density
                                val y = c.position.y / density
                                val id = c.id.value
                                if (c.pressed && !c.previousPressed && inChip(x, y)) { chipIds += id; chipDeadline = c.uptimeMillis + 600 }
                                if (id in chipIds) { if (!c.pressed) chipIds -= id; c.consume(); continue }
                                if (c.pressed) list += TrackpadGestures.Pointer(id, x, y)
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
    ) {
        StatusChip(status, modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp))
        if (dragging) {
            Canvas(Modifier.fillMaxSize().padding(3.dp)) {
                drawCircle(Palette.Accent, radius = size.minDimension / 2, style = androidx.compose.ui.graphics.drawscope.Stroke(2.dp.toPx()))
            }
        }
    }
}
