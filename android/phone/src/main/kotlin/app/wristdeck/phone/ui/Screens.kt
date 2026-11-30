package app.wristdeck.phone.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import app.wristdeck.core.HandshakeRejected
import app.wristdeck.core.LinkState
import app.wristdeck.core.Proto
import app.wristdeck.core.TcpTransport
import app.wristdeck.design.Body
import app.wristdeck.design.Chevron
import app.wristdeck.design.Digits
import app.wristdeck.design.Fonts
import app.wristdeck.design.Label
import app.wristdeck.design.Palette
import app.wristdeck.design.StatusChip
import app.wristdeck.link.LinkController
import app.wristdeck.link.TransportMode
import java.net.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val PHONE_VERSION = "0.6.0"

// MARK: Home

@Composable
fun HomeScreen(links: LinkController, onRemote: () -> Unit, onTrackpad: () -> Unit, onSettings: () -> Unit, onPair: () -> Unit) {
    val status by links.status.collectAsState()
    val needsPair = status.state == LinkState.NEEDS_PAIRING
    Column(Modifier.fillMaxSize().padding(horizontal = Phone.Gutter)) {
        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Heading("Wrist Deck", Modifier.weight(1f))
            RoundIconButton("Settings", onSettings) { pressed -> MoreDots(if (pressed) Color.Black else Palette.Text) }
        }
        Spacer(Modifier.height(4.dp))
        StatusChip(status, Modifier.padding(start = 0.dp))
        Spacer(Modifier.weight(1f))
        Tile("Remote", "Previous, next, play", accent = !needsPair, Modifier.fillMaxWidth().height(184.dp), onClick = { if (needsPair) onPair() else onRemote() }) { c ->
            Row { Chevron(left = true, color = c, size = 28.dp); Chevron(left = false, color = c, size = 28.dp) }
        }
        Spacer(Modifier.height(12.dp))
        Tile("Trackpad", "Tap, drag, scroll", accent = false, Modifier.fillMaxWidth().height(184.dp), onClick = { if (needsPair) onPair() else onTrackpad() }) { c ->
            Canvas(Modifier.size(28.dp)) {
                val s = 2.dp.toPx()
                drawRoundRect(c, Offset(s, size.height * 0.18f), Size(size.width - 2 * s, size.height * 0.64f), CornerRadius(5.dp.toPx()), style = Stroke(s))
            }
        }
        Spacer(Modifier.weight(1f))
        if (needsPair) {
            PillButton("Pair with your Mac", Modifier.fillMaxWidth(), accent = true, onClick = onPair)
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun MoreDots(color: Color) {
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        repeat(3) { Box(Modifier.size(4.dp).clip(CircleShape).background(color)) }
    }
}

/** Large home tile. Primary = white with black content; secondary = #1B1B1B. */
@Composable
private fun Tile(title: String, subtitle: String, accent: Boolean, modifier: Modifier, onClick: () -> Unit, glyph: @Composable (Color) -> Unit) {
    var pressed by remember { mutableStateOf(false) }
    val click by rememberUpdatedState(onClick)
    val bg = if (accent) (if (pressed) Palette.InvertPressed else Palette.Text) else (if (pressed) Palette.SurfaceHigh else Palette.Surface)
    val fg = if (accent) Color.Black else Palette.Text
    Column(
        modifier.clip(RoundedCornerShape(32.dp)).background(bg)
            .semantics { role = Role.Button }
            .pointerInput(Unit) { detectTapGestures(onPress = { pressed = true; tryAwaitRelease(); pressed = false }, onTap = { click() }) }
            .padding(24.dp),
    ) {
        glyph(fg)
        Spacer(Modifier.weight(1f))
        androidx.compose.foundation.text.BasicText(
            title,
            style = TextStyle(color = fg, fontSize = 24.sp, fontFamily = Fonts.Geist, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.01).em),
        )
        Spacer(Modifier.height(2.dp))
        Body(subtitle, color = fg.copy(alpha = 0.5f), size = 14.sp, align = TextAlign.Start)
    }
}

// MARK: Lists

@Composable
private fun ListScreen(onBack: () -> Unit, title: String, content: LazyListScope.() -> Unit) {
    Column(Modifier.fillMaxSize()) {
        TopBar(null, onBack)
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = Phone.Gutter, end = Phone.Gutter, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(Phone.GroupGap),
        ) {
            item { Heading(title, Modifier.padding(top = 4.dp)) }
            content()
        }
    }
}

private fun fmt(f: Float) = if (f == f.toInt().toFloat()) "%.1f".format(f) else "%.2f".format(f).trimEnd('0')

@Composable
fun SettingsScreen(links: LinkController, onBack: () -> Unit, onPair: () -> Unit, onDiagnostics: () -> Unit, onHidLab: () -> Unit) {
    val prefs by links.settings.prefs.collectAsState()
    val status by links.status.collectAsState()
    val paired by links.pairing.paired.collectAsState()
    val s = links.settings
    fun step(v: Float, d: Float, lo: Float, hi: Float) = (Math.round((v + d) * 100) / 100f).coerceIn(lo, hi)

    ListScreen(onBack, "Settings") {
        item {
            Group("Mac") {
                NavCard("Mac", if (paired) links.pairing.load()?.macName ?: "Paired" else "Not paired", attention = !paired, onClick = onPair)
                NavCard("Connection", if (prefs.transport == TransportMode.MAC_APP) "Mac app · Wi-Fi" else "Bluetooth · beta", onClick = {
                    s.update { it.copy(transport = if (it.transport == TransportMode.MAC_APP) TransportMode.BLUETOOTH_HID else TransportMode.MAC_APP) }
                    links.restart()
                })
            }
        }
        item {
            Group("Trackpad") {
                StepperCard("Pointer speed", fmt(prefs.sensitivity), { s.update { it.copy(sensitivity = step(it.sensitivity, -0.25f, 0.25f, 3f)) } }, { s.update { it.copy(sensitivity = step(it.sensitivity, 0.25f, 0.25f, 3f)) } })
                StepperCard("Acceleration", fmt(prefs.acceleration), { s.update { it.copy(acceleration = step(it.acceleration, -0.25f, 0f, 2f)) } }, { s.update { it.copy(acceleration = step(it.acceleration, 0.25f, 0f, 2f)) } })
                StepperCard("Scroll speed", fmt(prefs.scrollSpeed), { s.update { it.copy(scrollSpeed = step(it.scrollSpeed, -0.25f, 0.25f, 3f)) } }, { s.update { it.copy(scrollSpeed = step(it.scrollSpeed, 0.25f, 0.25f, 3f)) } })
                ToggleCard("Reverse scroll", prefs.reverseScroll) { s.update { it.copy(reverseScroll = !it.reverseScroll) } }
            }
        }
        item {
            Group("Remote") {
                ToggleCard("Volume keys change slides", prefs.volumeKeys) { s.update { it.copy(volumeKeys = !it.volumeKeys) } }
                ToggleCard("Keep screen on", prefs.keepAwake) { s.update { it.copy(keepAwake = !it.keepAwake) } }
                ToggleCard("Haptics", prefs.haptics) { links.haptics.enabled = !prefs.haptics; s.update { it.copy(haptics = !it.haptics) } }
            }
        }
        item {
            Group("Link") {
                if (status.connected) NavCard("Disconnect", onClick = { links.disconnect() })
                else NavCard("Reconnect", onClick = { links.restart() })
                NavCard("Diagnostics", "Latency", onClick = onDiagnostics)
                NavCard("Bluetooth HID lab", "Experiment", onClick = onHidLab)
                if (paired) NavCard("Forget Mac", "Unpair", attention = true, onClick = { links.forget() })
            }
        }
        item { Label("Wrist Deck $PHONE_VERSION", align = TextAlign.Start, modifier = Modifier.padding(start = 4.dp)) }
    }
}

// MARK: Pairing

/** The name the Mac shows for this phone: the user's device name, else the model. */
private fun deviceName(context: android.content.Context): String =
    runCatching { Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME) }.getOrNull()?.takeIf { it.isNotBlank() }
        ?: Build.MODEL ?: "Android phone"

@Composable
fun PairScreen(links: LinkController, onBack: () -> Unit, onDone: () -> Unit) {
    val found by links.wifi.found.collectAsState()
    val hasWifi by links.wifi.hasWifi.collectAsState()
    var phase by remember { mutableStateOf("search") } // search | manual | code | done | error
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(links.pairing.lastHost ?: "192.168.") }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val name = remember { deviceName(context) }

    DisposableEffect(Unit) {
        links.wifi.requestWifi()
        onDispose { }
    }

    fun pairWith(addr: InetSocketAddress) {
        phase = "code"; code = ""
        scope.launch {
            try {
                val p = withContext(Dispatchers.IO) {
                    links.transport.stop()
                    TcpTransport.pair(addr, links.pairing.deviceId, name, links.wifi.socketFactory) { c -> code = c }
                }
                links.pairing.save(p)
                links.pairing.lastHost = addr.address?.hostAddress
                links.pairing.lastPort = addr.port
                links.haptics.strong()
                phase = "done"
                links.restart()
                delay(900)
                onDone()
            } catch (e: HandshakeRejected) {
                error = if (e.code == Proto.ERR_NOT_PAIRING) "On the Mac, click Pair new device first." else "The Mac declined."
                phase = "error"; links.haptics.fail()
            } catch (e: Exception) {
                error = "Couldn't reach the Mac. Is the phone on the same Wi-Fi?"
                phase = "error"; links.haptics.fail()
            }
        }
    }

    when (phase) {
        "code", "done" -> Column(Modifier.fillMaxSize()) {
            TopBar(null, onBack)
            Column(Modifier.fillMaxSize().padding(horizontal = Phone.Gutter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Label(if (phase == "done") "Paired" else "Pairing code")
                Spacer(Modifier.height(12.dp))
                Digits(if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else "···", size = 64.sp)
                Spacer(Modifier.height(16.dp))
                Body(if (phase == "done") "Ready" else "Check that the Mac shows the same code, then click Allow.", size = 15.sp)
            }
        }
        "error" -> Column(Modifier.fillMaxSize()) {
            TopBar(null, onBack)
            Column(Modifier.fillMaxSize().padding(horizontal = Phone.Gutter), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Body(error, color = Palette.Red, size = 15.sp)
                Spacer(Modifier.height(20.dp))
                PillButton("Try again", Modifier.fillMaxWidth()) { phase = "search" }
            }
        }
        "manual" -> Column(Modifier.fillMaxSize()) {
            TopBar(null) { phase = "search" }
            Column(Modifier.fillMaxSize().padding(horizontal = Phone.Gutter), verticalArrangement = Arrangement.Center) {
                Label("Mac IP address", align = TextAlign.Start, modifier = Modifier.padding(start = 4.dp))
                Spacer(Modifier.height(8.dp))
                BasicTextField(
                    manual, { manual = it.filter { c -> c.isDigit() || c == '.' || c == ':' } },
                    textStyle = TextStyle(color = Palette.Text, fontSize = 20.sp, fontFamily = Fonts.Mono),
                    cursorBrush = SolidColor(Palette.Text),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().clip(Phone.CardShape).background(Palette.Surface).padding(18.dp),
                )
                Spacer(Modifier.height(16.dp))
                PillButton("Pair", Modifier.fillMaxWidth(), accent = true) {
                    val parts = manual.split(':')
                    val port = parts.getOrNull(1)?.toIntOrNull() ?: Proto.DEFAULT_PORT
                    pairWith(InetSocketAddress(parts[0], port))
                }
            }
        }
        else -> ListScreen(onBack, "Pair Mac") {
            item {
                Body(
                    if (!hasWifi) "Waiting for Wi-Fi…" else if (found.isEmpty()) "Looking for Macs. On the Mac, open Wrist Deck and click Pair new device." else "Choose your Mac.",
                    size = 15.sp, align = TextAlign.Start,
                )
            }
            item {
                Group(if (found.isEmpty()) null else "Nearby") {
                    found.forEach { m -> NavCard(m.name, m.address.address?.hostAddress, onClick = { pairWith(m.address) }) }
                    NavCard("No Mac listed?", "Enter IP address", onClick = { phase = "manual" })
                }
            }
        }
    }
}

// MARK: Diagnostics

@Composable
fun DiagnosticsScreen(links: LinkController, onBack: () -> Unit) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
    val d = links.transport.diagnostics
    val status by links.status.collectAsState()
    @Suppress("UNUSED_EXPRESSION") tick
    ListScreen(onBack, "Diagnostics") {
        item { StatusChip(status) }
        item {
            val r = d.rtt.summary()
            Column {
                Digits(if (r.count == 0L) "--" else "%.1f".format(r.p50 / 1000.0), size = 72.sp)
                Label("ms · round trip p50", size = 10.sp, align = TextAlign.Start)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().clip(Phone.CardShape).background(Palette.Surface).padding(horizontal = 16.dp, vertical = 10.dp)) {
                Stat("Round trip (network)", d.rtt.summary().toString())
                Stat("Mac inject p50 / p95", "%.2f / %.2f ms".format(d.macInjectP50 / 1000.0, d.macInjectP95 / 1000.0))
                Stat("Phone input handling", d.inputProcessing.summary().toString())
                Stat("Queue → socket", d.dispatch.summary().toString())
                Stat("Reconnect time", d.reconnect.summary().toString())
                Stat("Connects / drops", "${d.connects} / ${d.disconnects}")
            }
        }
        item { Body("Round trip is network only. End to end (touch to pixels) needs a slow-motion camera; see TESTING.md.", size = 13.sp, align = TextAlign.Start) }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(Phone.CardGap)) {
                PillButton("Ping ×100", Modifier.fillMaxWidth(), accent = true) { links.tcp.pingBurst(100) }
                PillButton("Reset", Modifier.fillMaxWidth()) { d.resetLatency() }
            }
        }
    }
}

// MARK: Bluetooth HID lab

@android.annotation.SuppressLint("MissingPermission") // permissions requested by the Start button
@Composable
fun HidLabScreen(links: LinkController, onBack: () -> Unit) {
    val hid = links.hid
    val log by hid.log.collectAsState()
    val bonded by hid.bonded.collectAsState()
    val context = LocalContext.current
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        if (r.values.all { it }) { hid.start(); hid.refreshBonded() }
    }
    val scope = rememberCoroutineScope()
    var hidStatus by remember { mutableStateOf(hid.status) }
    LaunchedEffect(Unit) { while (true) { hidStatus = hid.status; delay(300) } }

    ListScreen(onBack, "Bluetooth HID lab") {
        item { Body("Tests whether this phone can be a Bluetooth keyboard and mouse for the Mac, with no Mac app.", size = 14.sp, align = TextAlign.Start) }
        item { StatusChip(hidStatus) }
        item {
            Group("Steps") {
                PillButton("1 · Start", Modifier.fillMaxWidth(), accent = true) {
                    perms.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE))
                }
                PillButton("2 · Discoverable", Modifier.fillMaxWidth()) {
                    runCatching {
                        context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
                    }
                }
                Body("3 · On the Mac: System Settings → Bluetooth → connect this phone.", size = 13.sp, align = TextAlign.Start)
                bonded.forEach { dev -> NavCard(runCatching { dev.name }.getOrNull() ?: dev.address, "Connect", onClick = { hid.connectTo(dev) }) }
            }
        }
        item {
            Group("Try it") {
                PillButton("Send →", Modifier.fillMaxWidth()) { if (hid.keyTap(Proto.KEY_RIGHT)) links.haptics.press() else links.haptics.fail() }
                PillButton("Send space", Modifier.fillMaxWidth()) { if (hid.keyTap(Proto.KEY_SPACE)) links.haptics.press() else links.haptics.fail() }
                PillButton("Move circle", Modifier.fillMaxWidth()) {
                    scope.launch {
                        repeat(120) { i ->
                            val a = i / 120.0 * 2 * Math.PI
                            hid.move((Math.cos(a) * 6).toFloat(), (Math.sin(a) * 6).toFloat())
                            delay(8)
                        }
                    }
                }
                Body("Send report time: " + hid.diagnostics.dispatch.summary(), size = 12.sp, align = TextAlign.Start)
                PillButton("Use for Remote", Modifier.fillMaxWidth()) {
                    links.settings.update { it.copy(transport = TransportMode.BLUETOOTH_HID) }
                    links.restart()
                }
            }
        }
        item { Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { log.reversed().forEach { line -> Body(line, size = 11.sp, align = TextAlign.Start) } } }
    }
}
