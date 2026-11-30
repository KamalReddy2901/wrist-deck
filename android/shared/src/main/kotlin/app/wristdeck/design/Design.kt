package app.wristdeck.design

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import app.wristdeck.shared.R
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Nothing OS 5.0 tokens (shared with Kamal's other wrist apps). Monochrome on pure black;
 * "active" is shown by inversion (white fill, black content); red #D71921 appears at most twice
 * per screen and only for destructive, live or needs-attention states. No shadows, gradients,
 * blur or dividers: spacing separates things.
 */
object Palette {
    val Bg = Color(0xFF000000)
    val Surface = Color(0xFF1B1B1B)
    val SurfaceHigh = Color(0xFF2A2A2A)
    val Hairline = Color(0x1FFFFFFF)
    val Text = Color(0xFFFFFFFF)
    val Dim = Color(0x80FFFFFF)       // 50 %
    val Disabled = Color(0x2EFFFFFF)  // 18 %: disabled and unlit dots, never body text
    val DotOff = Color(0x24FFFFFF)    // 14 %: unlit Glyph dots
    val InvertPressed = Color(0xFFD1D1D1)
    val Red = Color(0xFFD71921)
}

/** 100 / 200 / 300 ms with a crisp, non-bouncy decelerate. */
object Motion {
    val Ease = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    const val MICRO = 100
    const val STANDARD = 200
    const val SCREEN = 300
}

object Fonts {
    private fun geist(w: Int) = Font(R.font.geist, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    private fun mono(w: Int) = Font(R.font.geist_mono, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))

    /** Body, titles, labels. */
    val Geist = FontFamily(geist(400), geist(500), geist(600))
    /** Numbers and units. */
    val Mono = FontFamily(mono(400), mono(500))
    /** Dot-matrix: one hero numeral per screen, nothing else. */
    val Doto = FontFamily(
        Font(R.font.doto, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700), FontVariation.Setting("ROND", 100f))),
    )
}

/** Uppercase kicker: 11sp/500, +0.10em, 50 % white. The only uppercase text in the app. */
@Composable
fun Label(text: String, color: Color = Palette.Dim, size: TextUnit = 11.sp, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    BasicText(
        text.uppercase(), modifier,
        style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Geist, fontWeight = FontWeight.Medium, letterSpacing = 0.10.em, textAlign = align),
        maxLines = 2,
    )
}

/** Sentence-case title, Geist 16/600, −0.01em. */
@Composable
fun Title(text: String, modifier: Modifier = Modifier, color: Color = Palette.Text, size: TextUnit = 16.sp) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em, textAlign = TextAlign.Center))
}

@Composable
fun Body(text: String, color: Color = Palette.Dim, size: TextUnit = 13.sp, modifier: Modifier = Modifier, align: TextAlign = TextAlign.Center) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Geist, textAlign = align))
}

/** Numeric value in Geist Mono. */
@Composable
fun Value(text: String, color: Color = Palette.Text, size: TextUnit = 16.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Mono, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center))
}

/** The one dot-matrix hero numeral on a screen. */
@Composable
fun Digits(text: String, color: Color = Palette.Text, size: TextUnit = 40.sp, modifier: Modifier = Modifier) {
    BasicText(text, modifier, style = TextStyle(color = color, fontSize = size, fontFamily = Fonts.Doto, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center))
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
 * Glyph status dot. READY: solid white. BUSY: one breathing dot (1.6 s opacity pulse) meaning
 * "waiting". ATTENTION: solid red. Only the BUSY state animates, and only that tiny dot redraws.
 */
@Composable
fun StatusDot(glyph: Glyph, size: Dp = 8.dp) {
    if (glyph == Glyph.BUSY) {
        val t = rememberInfiniteTransition(label = "breathe")
        val a by t.animateFloat(0.25f, 1f, infiniteRepeatable(tween(800, easing = Motion.Ease), RepeatMode.Reverse), label = "a")
        Canvas(Modifier.size(size)) { drawCircle(Palette.Text.copy(alpha = a)) }
    } else {
        Canvas(Modifier.size(size)) { drawCircle(if (glyph == Glyph.READY) Palette.Text else Palette.Red) }
    }
}

/** Status line: Glyph dot + Mac name or reason. Long-press leaves a control screen. */
@Composable
fun StatusChip(status: LinkStatus, modifier: Modifier = Modifier, onLongPress: (() -> Unit)? = null) {
    val g = glyphFor(status)
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .then(if (onLongPress != null) Modifier.pointerInput(onLongPress) { detectTapGestures(onLongPress = { onLongPress() }) } else Modifier)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        StatusDot(g, 7.dp)
        Spacer(Modifier.width(6.dp))
        Body(statusText(status), color = when (g) { Glyph.READY -> Palette.Text; Glyph.BUSY -> Palette.Dim; Glyph.ATTENTION -> Palette.Red }, size = 12.sp)
    }
}

/**
 * A control that fires on touch-down (like a physical remote button) rather than on release,
 * which removes the 50-150 ms a release-triggered button adds. A re-press within [guardMs] is
 * ignored to stop finger bounce double-firing; one press is always exactly one action.
 * Pressed state is shown by inversion and switches instantly (no animation on the input path).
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
    val fire by rememberUpdatedState(onPress)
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

@Composable
fun Chevron(left: Boolean, color: Color, size: Dp) {
    Canvas(Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val p = Path().apply {
            if (left) { moveTo(w * 0.62f, h * 0.18f); lineTo(w * 0.28f, h * 0.5f); lineTo(w * 0.62f, h * 0.82f) }
            else { moveTo(w * 0.38f, h * 0.18f); lineTo(w * 0.72f, h * 0.5f); lineTo(w * 0.38f, h * 0.82f) }
        }
        drawPath(p, color, style = Stroke(width = 2.dp.toPx().coerceAtLeast(w * 0.08f), cap = StrokeCap.Round, join = StrokeJoin.Round))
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

/** Pill switch: on = inverted (white track, black dot). Dot slides in 100 ms. */
@Composable
fun PillSwitch(on: Boolean) {
    val x by animateDpAsState(if (on) 16.dp else 0.dp, tween(Motion.MICRO, easing = Motion.Ease), label = "switch")
    Box(
        Modifier.width(36.dp).height(20.dp).clip(RoundedCornerShape(50))
            .background(if (on) Palette.Text else Palette.SurfaceHigh)
            .padding(3.dp),
    ) {
        Box(Modifier.offset(x = x).size(14.dp).clip(CircleShape).background(if (on) Color.Black else Palette.Dim))
    }
}

/** 40dp visual inside a 48dp touch target. */
@Composable
fun Stepper(sym: String, onClick: () -> Unit) {
    Box(
        Modifier.size(48.dp).pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) },
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.size(38.dp).clip(CircleShape).background(Palette.SurfaceHigh), contentAlignment = Alignment.Center) {
            Value(sym, size = 18.sp)
        }
    }
}

