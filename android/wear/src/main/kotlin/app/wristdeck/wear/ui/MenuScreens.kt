package app.wristdeck.wear.ui

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.ScalingLazyListScope
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import app.wristdeck.core.HandshakeRejected
import app.wristdeck.core.LinkState
import app.wristdeck.core.Proto
import app.wristdeck.core.TcpTransport
import app.wristdeck.wear.FoundMac
import app.wristdeck.wear.LinkController
import app.wristdeck.wear.TransportMode
import java.net.InetSocketAddress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(links: LinkController, onRemote: () -> Unit, onTrackpad: () -> Unit, onSettings: () -> Unit, onPair: () -> Unit) {
    val status by links.status.collectAsState()
    val needsPair = status.state == LinkState.NEEDS_PAIRING
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StatusChip(status)
            Spacer(Modifier.height(10.dp))
            MenuButton("Remote", 158.dp, 56.dp, accent = true) { if (needsPair) onPair() else onRemote() }
            Spacer(Modifier.height(8.dp))
            MenuButton("Trackpad", 158.dp, 56.dp) { if (needsPair) onPair() else onTrackpad() }
            Spacer(Modifier.height(10.dp))
            Box(
                Modifier.clip(RoundedCornerShape(50)).padding(horizontal = 14.dp, vertical = 6.dp)
                    .pointerInput(Unit) { detectTapGestures(onTap = { if (needsPair) onPair() else onSettings() }) },
            ) { Label(if (needsPair) "Pair Mac" else "Settings", color = Palette.Dim, size = 10.sp) }
        }
    }
}

@Composable
private fun ListScreen(content: ScalingLazyListScope.() -> Unit) {
    val state = rememberScalingLazyListState()
    ScalingLazyColumn(
        Modifier.fillMaxSize(),
        state = state,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        content = content,
    )
}

private fun fmt(f: Float) = if (f == f.toInt().toFloat()) "%.1f".format(f) else "%.2f".format(f).trimEnd('0')

@Composable
fun SettingsScreen(links: LinkController, onPair: () -> Unit, onDiagnostics: () -> Unit, onHidLab: () -> Unit) {
    val prefs by links.settings.prefs.collectAsState()
    val status by links.status.collectAsState()
    val paired by links.pairing.paired.collectAsState()
    val s = links.settings
    fun step(v: Float, d: Float, lo: Float, hi: Float) = (Math.round((v + d) * 100) / 100f).coerceIn(lo, hi)

    ListScreen {
        item { Digits("SETUP", size = 20.sp, modifier = Modifier.padding(top = 18.dp)) }
        item { SettingRow("Mac", if (paired) links.pairing.load()?.macName ?: "Paired" else "Not paired · tap to pair", onClick = onPair) }
        item {
            SettingRow("Connection", if (prefs.transport == TransportMode.MAC_APP) "Mac app · Wi-Fi" else "Bluetooth · beta", onClick = {
                s.update { it.copy(transport = if (it.transport == TransportMode.MAC_APP) TransportMode.BLUETOOTH_HID else TransportMode.MAC_APP) }
                links.restart()
            })
        }
        item { SettingRow("Pointer speed", fmt(prefs.sensitivity), { s.update { it.copy(sensitivity = step(it.sensitivity, -0.25f, 0.25f, 3f)) } }, { s.update { it.copy(sensitivity = step(it.sensitivity, 0.25f, 0.25f, 3f)) } }) }
        item { SettingRow("Acceleration", fmt(prefs.acceleration), { s.update { it.copy(acceleration = step(it.acceleration, -0.25f, 0f, 2f)) } }, { s.update { it.copy(acceleration = step(it.acceleration, 0.25f, 0f, 2f)) } }) }
        item { SettingRow("Scroll speed", fmt(prefs.scrollSpeed), { s.update { it.copy(scrollSpeed = step(it.scrollSpeed, -0.25f, 0.25f, 3f)) } }, { s.update { it.copy(scrollSpeed = step(it.scrollSpeed, 0.25f, 0.25f, 3f)) } }) }
        item { ToggleRow("Reverse scroll", prefs.reverseScroll) { s.update { it.copy(reverseScroll = !it.reverseScroll) } } }
        item { ToggleRow("Keep screen on", prefs.keepAwake) { s.update { it.copy(keepAwake = !it.keepAwake) } } }
        item { ToggleRow("Bezel changes slides", prefs.bezelSlides) { s.update { it.copy(bezelSlides = !it.bezelSlides) } } }
        item { ToggleRow("Haptics", prefs.haptics) { links.haptics.enabled = !prefs.haptics; s.update { it.copy(haptics = !it.haptics) } } }
        item { SettingRow("Diagnostics", "Latency", onClick = onDiagnostics) }
        item { SettingRow("Bluetooth HID lab", "Experiment", onClick = onHidLab) }
        item {
            if (status.connected) SettingRow("Link", "Disconnect", onClick = { links.disconnect() })
            else SettingRow("Link", "Reconnect", onClick = { links.restart() })
        }
        if (paired) item { SettingRow("Forget Mac", "Unpair", attention = true, onClick = { links.forget() }) }
        item { Body("Wrist Deck 0.4.0", size = 10.sp, modifier = Modifier.padding(bottom = 24.dp)) }
    }
}

@Composable
fun PairScreen(links: LinkController, onDone: () -> Unit) {
    val found by links.wifi.found.collectAsState()
    val hasWifi by links.wifi.hasWifi.collectAsState()
    var phase by remember { mutableStateOf("search") } // search | manual | code | done | error
    var code by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var manual by remember { mutableStateOf(links.pairing.lastHost ?: "192.168.") }
    val scope = rememberCoroutineScope()
    val watchName = remember { Build.MODEL ?: "Galaxy Watch" }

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
                    TcpTransport.pair(addr, links.pairing.deviceId, watchName, links.wifi.socketFactory) { c -> code = c }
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
                error = if (e.code == Proto.ERR_NOT_PAIRING) "On the Mac, choose Pair New Watch first" else "Mac declined"
                phase = "error"; links.haptics.fail()
            } catch (e: Exception) {
                error = "Couldn't reach the Mac. Same Wi-Fi?"
                phase = "error"; links.haptics.fail()
            }
        }
    }

    when (phase) {
        "code", "done" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label(if (phase == "done") "Paired" else "Code", color = Palette.Dim, size = 10.sp)
                Spacer(Modifier.height(6.dp))
                Digits(if (code.length == 6) code.substring(0, 3) + " " + code.substring(3) else "···", size = 36.sp)
                Spacer(Modifier.height(8.dp))
                Body(if (phase == "done") "Ready" else "Check it matches on your Mac, then click Allow", modifier = Modifier.width(170.dp))
            }
        }
        "error" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Body(error, color = Palette.Red, modifier = Modifier.width(170.dp))
                Spacer(Modifier.height(10.dp))
                MenuButton("Try again", 130.dp, 44.dp) { phase = "search" }
            }
        }
        "manual" -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Label("Mac IP address", color = Palette.Dim, size = 10.sp)
                Spacer(Modifier.height(6.dp))
                BasicTextField(
                    manual, { manual = it.filter { c -> c.isDigit() || c == '.' || c == ':' } },
                    textStyle = TextStyle(color = Palette.Text, fontSize = 16.sp, fontFamily = Fonts.Mono, textAlign = TextAlign.Center),
                    cursorBrush = SolidColor(Palette.Text),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Done),
                    singleLine = true,
                    modifier = Modifier.width(170.dp).clip(RoundedCornerShape(20.dp)).background(Palette.Surface).padding(10.dp),
                )
                Spacer(Modifier.height(8.dp))
                MenuButton("Pair", 120.dp, 44.dp, accent = true) {
                    val parts = manual.split(':')
                    val port = parts.getOrNull(1)?.toIntOrNull() ?: Proto.DEFAULT_PORT
                    pairWith(InetSocketAddress(parts[0], port))
                }
            }
        }
        else -> ListScreen {
            item { Digits("PAIR", size = 20.sp, modifier = Modifier.padding(top = 18.dp)) }
            item { Body(if (!hasWifi) "Turning on Wi-Fi…" else if (found.isEmpty()) "Looking for Macs. On the Mac, open Wrist Deck → Pair New Watch" else "Choose your Mac", modifier = Modifier.width(170.dp)) }
            found.forEach { m: FoundMac -> item { SettingRow(m.address.address?.hostAddress ?: "", m.name, onClick = { pairWith(m.address) }) } }
            item { SettingRow("No Mac listed?", "Enter IP address", onClick = { phase = "manual" }) }
            item { Spacer(Modifier.height(20.dp)) }
        }
    }
}

@Composable
fun DiagnosticsScreen(links: LinkController) {
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); tick++ } }
    val d = links.transport.diagnostics
    val status by links.status.collectAsState()
    @Suppress("UNUSED_EXPRESSION") tick
    ListScreen {
        item { Digits("DIAG", size = 20.sp, modifier = Modifier.padding(top = 18.dp)) }
        item { Body(if (links.transport === links.tcp) "Wi-Fi link to Mac app" else "Bluetooth HID", color = Palette.Text) }
        item { Body(statusText(status)) }
        item {
            val r = d.rtt.summary()
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Digits(if (r.count == 0L) "--" else "%.1f".format(r.p50 / 1000.0), size = 34.sp)
                Label("ms round trip · p50", color = Palette.Dim, size = 9.sp)
            }
        }
        item { Stat("Round trip (network)", d.rtt.summary().toString()) }
        item { Stat("Mac inject p50 / p95", "%.2f / %.2f ms".format(d.macInjectP50 / 1000.0, d.macInjectP95 / 1000.0)) }
        item { Stat("Watch input handling", d.inputProcessing.summary().toString()) }
        item { Stat("Queue → socket", d.dispatch.summary().toString()) }
        item { Stat("Reconnect time", d.reconnect.summary().toString()) }
        item { Stat("Connects / drops", "${d.connects} / ${d.disconnects}") }
        item {
            Body("RTT is network only. End-to-end (touch to pixels) needs a slow-motion camera; see TESTING.md", size = 10.sp, modifier = Modifier.width(170.dp))
        }
        item { MenuButton("Ping ×100", 140.dp, 42.dp, accent = true) { links.tcp.pingBurst(100) } }
        item { MenuButton("Reset", 140.dp, 42.dp) { d.resetLatency() } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(Modifier.width(180.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Label(label, color = Palette.Dim, size = 9.sp)
        Body(value, color = Palette.Text, size = 11.sp)
    }
}

@android.annotation.SuppressLint("MissingPermission") // permissions requested by the Start button
@Composable
fun HidLabScreen(links: LinkController) {
    val hid = links.hid
    val log by hid.log.collectAsState()
    val bonded by hid.bonded.collectAsState()
    val context = LocalContext.current
    var granted by remember { mutableStateOf(false) }
    val perms = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        granted = r.values.all { it }
        if (granted) { hid.start(); hid.refreshBonded() }
    }
    val scope = rememberCoroutineScope()
    var hidStatus by remember { mutableStateOf(hid.status) }
    LaunchedEffect(Unit) { while (true) { hidStatus = hid.status; delay(300) } }

    ListScreen {
        item { Digits("HID LAB", size = 20.sp, modifier = Modifier.padding(top = 18.dp)) }
        item { Body("Tests whether this watch can be a Bluetooth keyboard and mouse for the Mac, with no Mac app.", modifier = Modifier.width(170.dp), size = 10.sp) }
        item { Body(statusText(hidStatus), color = Palette.Text) }
        item {
            MenuButton("1 · Start", 150.dp, 42.dp, accent = true) {
                perms.launch(arrayOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE))
            }
        }
        item {
            MenuButton("2 · Discoverable", 150.dp, 42.dp) {
                runCatching {
                    context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120))
                }
            }
        }
        item { Body("3 · On the Mac: System Settings → Bluetooth → connect the watch", size = 10.sp, modifier = Modifier.width(170.dp)) }
        bonded.forEach { dev ->
            item { SettingRow("Paired device", runCatching { dev.name }.getOrNull() ?: dev.address, onClick = { hid.connectTo(dev) }) }
        }
        item { MenuButton("Send →", 150.dp, 42.dp) { if (hid.keyTap(Proto.KEY_RIGHT)) links.haptics.press() else links.haptics.fail() } }
        item { MenuButton("Send space", 150.dp, 42.dp) { if (hid.keyTap(Proto.KEY_SPACE)) links.haptics.press() else links.haptics.fail() } }
        item {
            MenuButton("Move circle", 150.dp, 42.dp) {
                scope.launch {
                    repeat(120) { i ->
                        val a = i / 120.0 * 2 * Math.PI
                        hid.move((Math.cos(a) * 6).toFloat(), (Math.sin(a) * 6).toFloat())
                        delay(8)
                    }
                }
            }
        }
        item { Body("Send report time: " + hid.diagnostics.dispatch.summary(), size = 10.sp, modifier = Modifier.width(170.dp)) }
        item {
            MenuButton("Use for Remote", 150.dp, 42.dp) {
                links.settings.update { it.copy(transport = TransportMode.BLUETOOTH_HID) }
                links.restart()
            }
        }
        log.reversed().forEach { line -> item { Body(line, size = 9.sp, modifier = Modifier.width(180.dp)) } }
        item { Spacer(Modifier.height(24.dp)) }
    }
}
