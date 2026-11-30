package app.wristdeck.phone

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import app.wristdeck.design.Palette
import app.wristdeck.phone.ui.DiagnosticsScreen
import app.wristdeck.phone.ui.HomeScreen
import app.wristdeck.phone.ui.PairScreen
import app.wristdeck.phone.ui.RemoteScreen
import app.wristdeck.phone.ui.SettingsScreen
import app.wristdeck.phone.ui.TrackpadScreen
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the phone screens at a typical 412 × 915 dp size (Nothing Phone 3 class) and a small
 * 360 × 740 dp phone, and writes PNGs to build/screenshots for visual review. Not a pixel-diff
 * test: it fails only if a screen can't render.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val links get() = (ApplicationProvider.getApplicationContext<WristDeckPhoneApp>()).links

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent {
            Box(Modifier.fillMaxSize().background(Palette.Bg).testTag("screen")) { content() }
        }
        rule.waitForIdle()
        val bmp = rule.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val out = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private companion object { const val BIG = "w412dp-h915dp-mdpi"; const val SMALL = "w360dp-h740dp-mdpi" }

    @Config(qualifiers = BIG) @Test fun home() = shoot("home") { HomeScreen(links, {}, {}, {}, {}) }
    @Config(qualifiers = SMALL) @Test fun homeSmall() = shoot("home_small") { HomeScreen(links, {}, {}, {}, {}) }
    @Config(qualifiers = BIG) @Test fun remote() = shoot("remote") { RemoteScreen(links) {} }
    @Config(qualifiers = SMALL) @Test fun remoteSmall() = shoot("remote_small") { RemoteScreen(links) {} }
    @Config(qualifiers = BIG) @Test fun trackpad() = shoot("trackpad") { TrackpadScreen(links) {} }
    @Config(qualifiers = BIG) @Test fun settings() = shoot("settings") { SettingsScreen(links, {}, {}, {}, {}) }
    @Config(qualifiers = BIG) @Test fun pair() = shoot("pair") { PairScreen(links, {}) {} }
    @Config(qualifiers = BIG) @Test fun diagnostics() = shoot("diagnostics") { DiagnosticsScreen(links) {} }
}
