package app.wristdeck.phone

import android.graphics.Color
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.wristdeck.design.Palette
import app.wristdeck.phone.ui.DiagnosticsScreen
import app.wristdeck.phone.ui.HidLabScreen
import app.wristdeck.phone.ui.HomeScreen
import app.wristdeck.phone.ui.PairScreen
import app.wristdeck.phone.ui.RemoteScreen
import app.wristdeck.phone.ui.SettingsScreen
import app.wristdeck.phone.ui.TrackpadScreen

enum class Screen { HOME, REMOTE, TRACKPAD, SETTINGS, PAIR, DIAGNOSTICS, HID_LAB }

class MainActivity : ComponentActivity() {
    private val links get() = (application as WristDeckPhoneApp).links

    /**
     * Set by the Remote screen while "Volume keys change slides" is on: volume up = →,
     * volume down = ←. Key repeats are ignored so holding a key sends one press.
     */
    var volumeKeys: ((up: Boolean) -> Unit)? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        links.haptics.enabled = links.settings.prefs.value.haptics
        setContent {
            val stack = remember { mutableStateListOf(Screen.HOME) }
            val top by remember { derivedStateOf { stack.last() } }
            fun go(s: Screen) { stack.add(s) }
            fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else finish() }
            BackHandler { back() }

            Box(Modifier.fillMaxSize().background(Palette.Bg).safeDrawingPadding()) {
                when (top) {
                    Screen.HOME -> HomeScreen(links, { go(Screen.REMOTE) }, { go(Screen.TRACKPAD) }, { go(Screen.SETTINGS) }, { go(Screen.PAIR) })
                    Screen.REMOTE -> RemoteScreen(links, ::back)
                    Screen.TRACKPAD -> TrackpadScreen(links, ::back)
                    Screen.SETTINGS -> SettingsScreen(links, ::back, { go(Screen.PAIR) }, { go(Screen.DIAGNOSTICS) }, { go(Screen.HID_LAB) })
                    Screen.PAIR -> PairScreen(links, ::back) { stack.clear(); stack.add(Screen.HOME) }
                    Screen.DIAGNOSTICS -> DiagnosticsScreen(links, ::back)
                    Screen.HID_LAB -> HidLabScreen(links, ::back)
                }
            }
        }
    }

    private fun isVolume(keyCode: Int) = keyCode == KeyEvent.KEYCODE_VOLUME_UP || keyCode == KeyEvent.KEYCODE_VOLUME_DOWN

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val handler = volumeKeys
        if (handler != null && isVolume(keyCode)) {
            if (event.repeatCount == 0) handler(keyCode == KeyEvent.KEYCODE_VOLUME_UP)
            return true // consumed, so the volume never changes mid-talk
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (volumeKeys != null && isVolume(keyCode)) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onStart() {
        super.onStart()
        links.onForeground()
    }

    override fun onStop() {
        links.onBackground()
        super.onStop()
    }
}
