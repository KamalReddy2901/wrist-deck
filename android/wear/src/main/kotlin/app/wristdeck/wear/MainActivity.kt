package app.wristdeck.wear

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.wristdeck.wear.ui.DiagnosticsScreen
import app.wristdeck.wear.ui.HidLabScreen
import app.wristdeck.wear.ui.HomeScreen
import app.wristdeck.wear.ui.PairScreen
import app.wristdeck.wear.ui.Palette
import app.wristdeck.wear.ui.RemoteScreen
import app.wristdeck.wear.ui.SettingsScreen
import app.wristdeck.wear.ui.TrackpadScreen
import app.wristdeck.wear.ui.dotGrid

enum class Screen { HOME, REMOTE, TRACKPAD, SETTINGS, PAIR, DIAGNOSTICS, HID_LAB }

class MainActivity : ComponentActivity() {
    private val links get() = (application as WristDeckApp).links

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        links.haptics.enabled = links.settings.prefs.value.haptics
        setContent {
            // Tiny back stack; the watch's Back key pops it. Swipe-to-dismiss is disabled in the
            // theme so trackpad strokes can never close the app.
            val stack = remember { mutableStateListOf(Screen.HOME) }
            val top by remember { androidx.compose.runtime.derivedStateOf { stack.last() } }
            fun go(s: Screen) { stack.add(s) }
            fun back() { if (stack.size > 1) stack.removeAt(stack.lastIndex) else finish() }
            BackHandler { back() }

            Box(Modifier.fillMaxSize().background(Palette.Bg).then(if (top != Screen.TRACKPAD) Modifier.dotGrid() else Modifier)) {
                when (top) {
                    Screen.HOME -> HomeScreen(links, { go(Screen.REMOTE) }, { go(Screen.TRACKPAD) }, { go(Screen.SETTINGS) }, { go(Screen.PAIR) })
                    Screen.REMOTE -> RemoteScreen(links, ::back)
                    Screen.TRACKPAD -> TrackpadScreen(links, ::back)
                    Screen.SETTINGS -> SettingsScreen(links, { go(Screen.PAIR) }, { go(Screen.DIAGNOSTICS) }, { go(Screen.HID_LAB) })
                    Screen.PAIR -> PairScreen(links) { stack.clear(); stack.add(Screen.HOME) }
                    Screen.DIAGNOSTICS -> DiagnosticsScreen(links)
                    Screen.HID_LAB -> HidLabScreen(links)
                }
            }
        }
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
