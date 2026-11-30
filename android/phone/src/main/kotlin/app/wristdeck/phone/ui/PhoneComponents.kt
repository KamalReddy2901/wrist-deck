package app.wristdeck.phone.ui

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
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.wristdeck.core.LinkStatus
import app.wristdeck.design.Body
import app.wristdeck.design.Chevron
import app.wristdeck.design.Fonts
import app.wristdeck.design.Label
import app.wristdeck.design.Palette
import app.wristdeck.design.PillSwitch
import app.wristdeck.design.StatusChip
import app.wristdeck.design.Stepper
import app.wristdeck.design.Value

/** Phone layout constants: 20 dp side gutters, 20 dp card radius, 8 dp between cards. */
object Phone {
    val Gutter = 20.dp
    val CardShape = RoundedCornerShape(20.dp)
    val CardGap = 8.dp
    val GroupGap = 24.dp
}

/** Large sentence-case heading for the top of a phone screen. */
@Composable
fun Heading(text: String, modifier: Modifier = Modifier) {
    BasicText(
        text, modifier,
        style = TextStyle(color = Palette.Text, fontSize = 28.sp, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
    )
}

/** 48 dp hairline circle with a back chevron. */
@Composable
fun BackButton(onBack: () -> Unit) {
    RoundIconButton("Back", onBack) { pressed -> Chevron(left = true, color = if (pressed) Color.Black else Palette.Text, size = 20.dp) }
}

@Composable
fun RoundIconButton(description: String, onClick: () -> Unit, content: @Composable (pressed: Boolean) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    Box(
        Modifier.size(48.dp).clip(CircleShape).background(if (pressed) Palette.Text else Color.Transparent)
            .border(1.dp, Palette.Hairline, CircleShape)
            .semantics { contentDescription = description; role = Role.Button }
            .pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() }) },
        contentAlignment = Alignment.Center,
    ) { content(pressed) }
}

/** Back button on the left, link status on the right. */
@Composable
fun TopBar(status: LinkStatus?, onBack: (() -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) BackButton(onBack)
        Spacer(Modifier.weight(1f))
        if (status != null) StatusChip(status)
    }
}

/**
 * Stadium button, 56 dp tall. Primary = white with black text (never red). Secondary = #1B1B1B.
 * Ghost = hairline outline only. Pressed states invert or step up one surface.
 */
@Composable
fun PillButton(
    text: String,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
    ghost: Boolean = false,
    height: Dp = 56.dp,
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
        modifier.heightIn(min = 48.dp).height(height).clip(shape).background(bg)
            .then(if (ghost) Modifier.border(1.dp, Palette.Hairline, shape) else Modifier)
            .semantics { role = Role.Button }
            .pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() }) },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(
            text,
            style = TextStyle(color = if (accent) Color.Black else Palette.Text, fontSize = 16.sp, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center),
        )
    }
}

/** Kicker above a group of cards. */
@Composable
fun GroupLabel(text: String) {
    Label(text, align = TextAlign.Start, modifier = Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp))
}

@Composable
private fun Card(onClick: (() -> Unit)?, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp).clip(Phone.CardShape).background(Palette.Surface)
            .then(if (onClick != null) Modifier.pointerInput(onClick) { detectTapGestures(onTap = { onClick() }) } else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** Tappable card: title on the left, value on the right. [attention] turns the value red. */
@Composable
fun NavCard(title: String, value: String? = null, attention: Boolean = false, onClick: (() -> Unit)? = null) {
    Card(onClick) {
        Body(title, color = Palette.Text, size = 15.sp, align = TextAlign.Start, modifier = Modifier.weight(1f))
        if (value != null) {
            Spacer(Modifier.width(12.dp))
            Body(value, color = if (attention) Palette.Red else Palette.Dim, size = 14.sp, align = TextAlign.End)
        }
    }
}

@Composable
fun ToggleCard(title: String, on: Boolean, onToggle: () -> Unit) {
    Card(onToggle) {
        Body(title, color = Palette.Text, size = 15.sp, align = TextAlign.Start, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        PillSwitch(on)
    }
}

/** Title on the left; − value + on the right, value in Geist Mono. */
@Composable
fun StepperCard(title: String, value: String, onMinus: () -> Unit, onPlus: () -> Unit) {
    Card(null) {
        Body(title, color = Palette.Text, size = 15.sp, align = TextAlign.Start, modifier = Modifier.weight(1f))
        Stepper("−", onMinus)
        Value(value, size = 16.sp, modifier = Modifier.width(52.dp))
        Stepper("+", onPlus)
    }
}

@Composable
fun Stat(label: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Label(label, size = 10.sp, align = TextAlign.Start)
        Spacer(Modifier.height(2.dp))
        Value(value, size = 14.sp)
    }
}

/**
 * A mouse button: BUTTON_DOWN on touch-down, BUTTON_UP on release or cancel, so it can be held
 * while another finger moves on the trackpad (a physical-button drag). The up is always sent,
 * including when the screen goes away mid-press.
 */
@Composable
fun HoldButton(text: String, modifier: Modifier, onDown: () -> Unit, onUp: () -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val down by rememberUpdatedState(onDown)
    val up by rememberUpdatedState(onUp)
    val shape = RoundedCornerShape(20.dp)
    DisposableEffect(Unit) { onDispose { if (pressed) { pressed = false; up() } } }
    Box(
        modifier.clip(shape).background(if (pressed) Palette.Text else Palette.Surface)
            .semantics { role = Role.Button }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false).consume()
                    pressed = true
                    down()
                    try { waitForUpOrCancellation() } finally { if (pressed) { pressed = false; up() } }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        BasicText(text, style = TextStyle(color = if (pressed) Color.Black else Palette.Text, fontSize = 15.sp, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold))
    }
}

/** Vertical stack with card spacing, for building groups inside lazy lists. */
@Composable
fun Group(label: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Phone.CardGap)) {
        if (label != null) GroupLabel(label)
        content()
    }
}
