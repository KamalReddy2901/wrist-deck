package app.wristdeck.wear.ui

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.wristdeck.core.LinkState
import app.wristdeck.core.LinkStatus
import app.wristdeck.wear.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Nothing-style system shared with the other wrist apps: true black, faint dot grid, white
 * type, white pill primaries, and one crimson red reserved for things that need attention.
 */
object Palette {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF111111)
    val Line = Color(0xFF2A2A2A)
    val Text = Color(0xFFFFFFFF)
    val Dim = Color(0xFF8A8A8A)
    val Faint = Color(0xFF3A3A3A)
    val Dot = Color(0xFF1A1A1A)
    val PillPressed = Color(0xFFBDBDBD)
    /** Nothing red. Attention only: errors, offline, "needs action". */
    val Red = Color(0xFFD71921)
}

object Fonts {
    /** Dot-matrix: numbers and short titles only. */
    val Doto = FontFamily(
        Font(R.font.doto, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700), FontVariation.Setting("ROND", 100f))),
    )
    /** Small uppercase labels. */
    val Mono = FontFamily(Font(R.font.space_mono, FontWeight.Normal), Font(R.font.space_mono_bold, FontWeight.Bold))
    /** Body copy. */
    val Grotesk = FontFamily(
        Font(R.font.space_grotesk, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.space_grotesk, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
    )
}

/** Faint dot grid, computed once per size and drawn behind content (no per-frame work). */
fun Modifier.dotGrid(step: Dp = 12.dp): Modifier = drawWithCache {
    val s = step.toPx()
    val r = 0.9.dp.toPx()
    val cx = size.width / 2; val cy = size.height / 2
    val rad = minOf(cx, cy) - s / 2
    val pts = ArrayList<Offset>()
    var y = cy % s
    while (y < size.height) {
        var x = cx % s
        while (x < size.width) {
            val dx = x - cx; val dy = y - cy
            if (dx * dx + dy * dy < rad * rad) pts += Offset(x, y)
            x += s
        }
        y += s
    }
    onDrawBehind { for (p in pts) drawCircle(Palette.Dot, r, p) }
}

@Composable
fun Label(
    text: String,
    color: Color = Palette.Text,
    size: TextUnit = 11.sp,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Normal,
    align: TextAlign = TextAlign.Center,
) {
    BasicText(
        text.uppercase(), modifier,
        style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Mono, fontWeight = weight, letterSpacing = 0.08.em, textAlign = align),
        maxLines = 2,
    )
}

/** Dot-matrix numerals and two-word titles. */
@Composable
fun Digits(text: String, color: Color = Palette.Text, size: TextUnit = 30.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Doto, fontWeight = FontWeight.Bold, letterSpacing = 0.06.em, textAlign = TextAlign.Center))
}

@Composable
fun Body(text: String, color: Color = Palette.Dim, size: TextUnit = 12.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Grotesk, textAlign = TextAlign.Center))
}

enum class Glyph { READY, BUSY, ATTENTION }

fun glyphFor(s: LinkStatus) = when (s.state) {
    LinkState.CONNECTED -> if (s.detail == null) Glyph.READY else Glyph.ATTENTION
    LinkState.CONNECTING -> Glyph.BUSY
    else -> Glyph.ATTENTION
}

fun statusText(s: LinkStatus): String = when (s.state) {
    LinkState.CONNECTED -> s.detail ?: (s.peerName ?: "Connected")
    LinkState.CONNECTING -> s.detail ?: "Connecting"
    LinkState.NEEDS_PAIRING -> s.detail ?: "Not paired"
    LinkState.UNSUPPORTED -> s.detail ?: "Unavailable"
    LinkState.IDLE -> s.detail ?: "Offline"
}

/**
 * Glyph-style ring of dots. READY: every dot lit. BUSY: alternate dots, dim. ATTENTION: dim ring
 * with a red centre dot. Static, so it costs nothing while you're pressing buttons.
 */
@Composable
fun GlyphRing(glyph: Glyph, size: Dp = 14.dp, dots: Int = 8) {
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2
        val dotR = r * 0.17f
        val ring = r - dotR
        for (i in 0 until dots) {
            val a = 2 * PI * i / dots - PI / 2
            val c = when (glyph) {
                Glyph.READY -> Palette.Text
                Glyph.BUSY -> if (i % 2 == 0) Palette.Dim else Palette.Faint
                Glyph.ATTENTION -> Palette.Faint
            }
            drawCircle(c, dotR, Offset(center.x + ring * cos(a).toFloat(), center.y + ring * sin(a).toFloat()))
        }
        if (glyph == Glyph.ATTENTION) drawCircle(Palette.Red, dotR * 1.4f, center)
    }
}

/** Status pill. Long-press it to leave a control screen (a tap would be too easy to hit). */
@Composable
fun StatusChip(status: LinkStatus, modifier: Modifier = Modifier, onLongPress: (() -> Unit)? = null) {
    val g = glyphFor(status)
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .then(if (onLongPress != null) Modifier.pointerInput(onLongPress) { detectTapGestures(onLongPress = { onLongPress() }) } else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        GlyphRing(g, 12.dp)
        Spacer(Modifier.width(6.dp))
        Label(statusText(status), color = if (g == Glyph.ATTENTION) Palette.Red else if (g == Glyph.READY) Palette.Text else Palette.Dim, size = 9.sp)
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
    border: Color? = null,
    guardMs: Long = 70,
    onPress: () -> Unit,
    content: @Composable (pressed: Boolean) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    var lastFire by remember { mutableStateOf(0L) }
    val fire by rememberUpdatedState(onPress)
    Box(
        modifier
            .clip(shape)
            .background(if (pressed) pressedColor else color)
            .then(if (border != null && !pressed) Modifier.border(1.dp, border, shape) else Modifier)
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

/** Pill button that acts on tap. Primary = white pill with black text; secondary = outlined. */
@Composable
fun MenuButton(text: String, width: Dp, height: Dp, accent: Boolean = false, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val shape = RoundedCornerShape(50)
    Box(
        Modifier.width(width).height(height).clip(shape)
            .background(
                when {
                    accent && pressed -> Palette.PillPressed
                    accent -> Palette.Text
                    pressed -> Palette.Line
                    else -> Palette.Surface
                }
            )
            .then(if (!accent) Modifier.border(1.dp, Palette.Line, shape) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() })
            },
        contentAlignment = Alignment.Center,
    ) { Label(text, color = if (accent) Color.Black else Palette.Text, size = 13.sp, weight = FontWeight.Bold) }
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
        drawRect(color, topLeft = Offset(w * 0.58f, h * 0.2f), size = androidx.compose.ui.geometry.Size(bw, h * 0.6f))
        drawRect(color, topLeft = Offset(w * 0.80f, h * 0.2f), size = androidx.compose.ui.geometry.Size(bw, h * 0.6f))
    }
}

/** Pill switch with a sliding dot. */
@Composable
fun PillSwitch(on: Boolean) {
    val x by animateDpAsState(if (on) 16.dp else 0.dp, tween(140), label = "switch")
    Box(
        Modifier.width(34.dp).height(18.dp).clip(RoundedCornerShape(50))
            .background(if (on) Palette.Text else Palette.Bg)
            .border(1.dp, if (on) Palette.Text else Palette.Faint, RoundedCornerShape(50))
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = x).size(12.dp).clip(CircleShape).background(if (on) Color.Black else Palette.Dim))
    }
}

private val rowShape = RoundedCornerShape(22.dp)

/** Settings row: small mono label over a value, optional − / + steppers. */
@Composable
fun SettingRow(label: String, value: String, onMinus: (() -> Unit)? = null, onPlus: (() -> Unit)? = null, attention: Boolean = false, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.width(190.dp).clip(rowShape).background(Palette.Surface).border(1.dp, Palette.Line, rowShape)
            .then(if (onClick != null) Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) } else Modifier)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onMinus != null) Stepper("−", onMinus)
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Label(label, color = Palette.Dim, size = 9.sp)
            Spacer(Modifier.height(2.dp))
            if (onMinus != null) Digits(value, size = 18.sp)
            else Body(value, color = if (attention) Palette.Red else Palette.Text, size = 13.sp)
        }
        if (onPlus != null) Stepper("+", onPlus)
    }
}

/** On/off row with a pill switch. */
@Composable
fun ToggleRow(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.width(190.dp).clip(rowShape).background(Palette.Surface).border(1.dp, Palette.Line, rowShape)
            .pointerInput(onToggle) { detectTapGestures(onTap = { onToggle() }) }
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Label(label, size = 10.sp, align = TextAlign.Start, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        PillSwitch(on)
    }
}

@Composable
private fun Stepper(sym: String, onClick: () -> Unit) {
    Box(
        Modifier.size(30.dp).clip(CircleShape).border(1.dp, Palette.Faint, CircleShape)
            .pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) },
        contentAlignment = Alignment.Center,
    ) { Label(sym, size = 15.sp, weight = FontWeight.Bold) }
}

/** Glyph-style dotted ring around the whole round display (shown while dragging). */
@Composable
fun EdgeGlyphRing(color: Color = Palette.Text, dots: Int = 60) {
    Canvas(Modifier.fillMaxSize().padding(4.dp)) {
        val r = size.minDimension / 2 - 2.dp.toPx()
        val dr = 1.6.dp.toPx()
        for (i in 0 until dots) {
            val a = 2 * PI * i / dots
            drawCircle(color, dr, Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
        }
    }
}

