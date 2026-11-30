package app.wristdeck.wear.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.wristdeck.core.LinkState
import app.wristdeck.core.LinkStatus

/** One accent, monochrome everything else, true black for OLED. */
object Palette {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF151515)
    val SurfacePressed = Color(0xFF2C2C2C)
    val Line = Color(0xFF2A2A2A)
    val Text = Color(0xFFFFFFFF)
    val Dim = Color(0xFF8C8C8C)
    val Faint = Color(0xFF3A3A3A)
    val Accent = Color(0xFFFF5A1F)
    val AccentPressed = Color(0xFFFF8A5C)
    val Dot = Color(0xFF1C1C1C)
}

@Composable
fun Label(
    text: String,
    color: Color = Palette.Text,
    size: TextUnit = 12.sp,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Medium,
    align: TextAlign = TextAlign.Center,
) {
    BasicText(
        text.uppercase(),
        modifier,
        style = TextStyle(
            color = color, fontSize = size, fontFamily = FontFamily.Monospace,
            fontWeight = weight, letterSpacing = 0.14.em, textAlign = align,
        ),
        maxLines = 2,
    )
}

@Composable
fun Body(text: String, color: Color = Palette.Dim, size: TextUnit = 12.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, textAlign = TextAlign.Center))
}

fun dotColor(s: LinkStatus) = when (s.state) {
    LinkState.CONNECTED -> if (s.detail == null) Palette.Accent else Palette.Text
    LinkState.CONNECTING -> Palette.Dim
    else -> Palette.Faint
}

fun statusText(s: LinkStatus): String = when (s.state) {
    LinkState.CONNECTED -> s.detail ?: (s.peerName ?: "Connected")
    LinkState.CONNECTING -> s.detail ?: "Connecting"
    LinkState.NEEDS_PAIRING -> s.detail ?: "Not paired"
    LinkState.UNSUPPORTED -> s.detail ?: "Unavailable"
    LinkState.IDLE -> s.detail ?: "Offline"
}

/** Small status pill. Long-press it to leave a control screen (a tap would be too easy to hit). */
@Composable
fun StatusChip(status: LinkStatus, onLongPress: (() -> Unit)? = null, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .then(if (onLongPress != null) Modifier.pointerInput(onLongPress) { detectTapGestures(onLongPress = { onLongPress() }) } else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        val c = dotColor(status)
        Box(
            Modifier.size(7.dp).clip(CircleShape)
                .then(if (status.connected) Modifier.background(c) else Modifier.border(1.5.dp, c, CircleShape))
        )
        Spacer(Modifier.width(6.dp))
        Label(statusText(status), color = if (status.connected) Palette.Text else Palette.Dim, size = 10.sp)
    }
}

/**
 * A control that fires on touch-down (like a physical remote button) rather than on release,
 * which removes the 50-150 ms a release-triggered button adds. A re-press within [guardMs] is
 * ignored to stop finger bounce double-firing; one press is always exactly one action.
 */
@Composable
fun PressButton(
    modifier: Modifier,
    shape: RoundedCornerShape,
    color: Color,
    pressedColor: Color,
    guardMs: Long = 70,
    onPress: () -> Unit,
    content: @Composable (pressed: Boolean) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    var lastFire by remember { mutableStateOf(0L) }
    val fire by androidx.compose.runtime.rememberUpdatedState(onPress)
    Box(
        modifier
            .clip(shape)
            .background(if (pressed) pressedColor else color)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    if (down.uptimeMillis - lastFire >= guardMs) {
                        lastFire = down.uptimeMillis
                        fire()
                    }
                    pressed = true
                    waitForUpOrCancellation()
                    pressed = false
                }
            },
        contentAlignment = Alignment.Center,
    ) { content(pressed) }
}

/** Large rounded menu button that acts on tap (navigation, not input). */
@Composable
fun MenuButton(text: String, width: Dp, height: Dp, accent: Boolean = false, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val click by androidx.compose.runtime.rememberUpdatedState(onClick)
    Box(
        Modifier.width(width).height(height).clip(RoundedCornerShape(50))
            .background(
                when {
                    accent && pressed -> Palette.AccentPressed
                    accent -> Palette.Accent
                    pressed -> Palette.SurfacePressed
                    else -> Palette.Surface
                }
            )
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() })
            },
        contentAlignment = Alignment.Center,
    ) { Label(text, color = if (accent) Color.Black else Palette.Text, size = 14.sp, weight = FontWeight.Bold) }
}

@Composable
fun Chevron(left: Boolean, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            if (left) { moveTo(w * 0.62f, h * 0.18f); lineTo(w * 0.28f, h * 0.5f); lineTo(w * 0.62f, h * 0.82f) }
            else { moveTo(w * 0.38f, h * 0.18f); lineTo(w * 0.72f, h * 0.5f); lineTo(w * 0.38f, h * 0.82f) }
        }
        drawPath(p, color, style = Stroke(width = w * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun PlayPauseGlyph(color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val tri = Path().apply { moveTo(w * 0.08f, h * 0.2f); lineTo(w * 0.46f, h * 0.5f); lineTo(w * 0.08f, h * 0.8f); close() }
        drawPath(tri, color)
        val bw = w * 0.12f
        drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.58f, h * 0.2f), size = androidx.compose.ui.geometry.Size(bw, h * 0.6f))
        drawRect(color, topLeft = androidx.compose.ui.geometry.Offset(w * 0.80f, h * 0.2f), size = androidx.compose.ui.geometry.Size(bw, h * 0.6f))
    }
}

/** A settings row: label on top, value below, optional − / + steppers. */
@Composable
fun SettingRow(label: String, value: String, onMinus: (() -> Unit)? = null, onPlus: (() -> Unit)? = null, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.width(190.dp).clip(RoundedCornerShape(24.dp)).background(Palette.Surface)
            .then(if (onClick != null) Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) } else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onMinus != null) Stepper("−", onMinus)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(label, color = Palette.Dim, size = 9.sp)
            Spacer(Modifier.height(2.dp))
            Label(value, size = 12.sp, weight = FontWeight.Bold)
        }
        if (onPlus != null) Stepper("+", onPlus)
    }
}

@Composable
private fun Stepper(sym: String, onClick: () -> Unit) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(Palette.SurfacePressed)
            
            .pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) },
        contentAlignment = Alignment.Center,
    ) { Label(sym, size = 16.sp, weight = FontWeight.Bold) }
}
