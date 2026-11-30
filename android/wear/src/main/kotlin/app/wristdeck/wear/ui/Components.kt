package app.wristdeck.wear.ui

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
import app.wristdeck.design.*
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Stadium button, ≥48dp tall. Primary = white with black text (never red). Secondary = #1B1B1B.
 * Ghost = hairline outline only.
 */
@Composable
fun MenuButton(
    text: String,
    widthFraction: Float = 0.74f,
    height: Dp = 52.dp,
    accent: Boolean = false,
    ghost: Boolean = false,
    onClick: () -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val shape = RoundedCornerShape(50)
    val bg = when {
        accent -> if (pressed) Palette.InvertPressed else Palette.Text
        ghost -> if (pressed) Palette.Surface else Color.Transparent
        else -> if (pressed) Palette.SurfaceHigh else Palette.Surface
    }
    Box(
        Modifier.fillMaxWidth(widthFraction).heightIn(min = 48.dp).height(height).clip(shape).background(bg)
            .then(if (ghost) Modifier.border(1.dp, Palette.Hairline, shape) else Modifier)
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() })
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = TextStyle(color = if (accent) Color.Black else Palette.Text, fontSize = 15.sp, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        )
    }
}

/** 48 dp hairline circle with three dots: the "more" entry point (Settings) on Home. */
@Composable
fun MoreButton(description: String, onClick: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (pressed) Palette.Surface else Color.Transparent)
            .border(1.dp, Palette.Hairline, CircleShape)
            .semantics { contentDescription = description; role = Role.Button }
            .pointerInput(Unit) {
                detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() })
            },
        contentAlignment = Alignment.Center,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            repeat(3) { Box(Modifier.size(4.dp).clip(CircleShape).background(Palette.Text)) }
        }
    }
}

private val rowShape = RoundedCornerShape(16.dp)

/** Settings card: kicker over a value, optional − / + steppers (values in Geist Mono). */
@Composable
fun SettingRow(label: String, value: String, onMinus: (() -> Unit)? = null, onPlus: (() -> Unit)? = null, attention: Boolean = false, onClick: (() -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth(0.9f).heightIn(min = 52.dp).clip(rowShape).background(Palette.Surface)
            .then(if (onClick != null) Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) } else Modifier)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Kicker on its own line so long labels never wrap beside the steppers on 192 dp.
        Label(label, size = 10.sp, modifier = Modifier.padding(horizontal = 8.dp))
        Spacer(Modifier.height(2.dp))
        if (onMinus != null && onPlus != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Stepper("−", onMinus)
                Value(value, size = 17.sp, modifier = Modifier.width(56.dp))
                Stepper("+", onPlus)
            }
        } else {
            Body(value, color = if (attention) Palette.Red else Palette.Text, size = 14.sp, modifier = Modifier.padding(horizontal = 8.dp))
        }
    }
}

/** On/off card with a pill switch. Title in sentence case. */
@Composable
fun ToggleRow(label: String, on: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth(0.9f).heightIn(min = 52.dp).clip(rowShape).background(Palette.Surface)
            .pointerInput(onToggle) { detectTapGestures(onTap = { onToggle() }) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Body(label, color = Palette.Text, size = 14.sp, align = TextAlign.Start, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        PillSwitch(on)
    }
}

/**
 * Glyph bezel ring: 48 dots around the round display. Unlit dots are 14 % white; [lit] lights
 * all of them (used while a drag is held). Static: drawn once, redrawn only when [lit] changes.
 */
@Composable
fun BezelRing(lit: Boolean, dots: Int = 48) {
    Canvas(Modifier.fillMaxSize()) {
        val dr = 1.5.dp.toPx()
        val r = size.minDimension / 2 - 5.dp.toPx()
        val c = if (lit) Palette.Text else Palette.DotOff
        for (i in 0 until dots) {
            val a = 2 * PI * i / dots - PI / 2
            drawCircle(c, dr, Offset(center.x + r * cos(a).toFloat(), center.y + r * sin(a).toFloat()))
        }
    }
}
