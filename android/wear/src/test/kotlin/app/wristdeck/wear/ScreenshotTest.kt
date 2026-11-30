package app.wristdeck.wear

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.test.core.app.ApplicationProvider
import app.wristdeck.wear.ui.HomeScreen
import app.wristdeck.wear.ui.Palette
import app.wristdeck.wear.ui.RemoteScreen
import app.wristdeck.wear.ui.SettingsScreen
import app.wristdeck.wear.ui.TrackpadScreen
import java.io.File
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders the main screens on round 192 dp (small Wear) and 227 dp (Galaxy Watch 7 44 mm,
 * 480 px at xhdpi) displays and writes PNGs to build/screenshots for visual review. Not a
 * pixel-diff test: it fails only if a screen can't render.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()
    private val links get() = (ApplicationProvider.getApplicationContext<WristDeckApp>()).links

    private fun shoot(name: String, content: @Composable () -> Unit) {
        rule.setContent {
            Box(Modifier.fillMaxSize().clip(CircleShape).background(Palette.Bg).testTag("screen")) { content() }
        }
        rule.waitForIdle()
        val bmp = rule.onNodeWithTag("screen").captureToImage().asAndroidBitmap()
        val out = File("build/screenshots/$name.png").apply { parentFile!!.mkdirs() }
        out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Config(qualifiers = "w192dp-h192dp-round-xhdpi") @Test fun home192() = shoot("home_192") { HomeScreen(links, {}, {}, {}, {}) }
    @Config(qualifiers = "w192dp-h192dp-round-xhdpi") @Test fun remote192() = shoot("remote_192") { RemoteScreen(links) {} }
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi") @Test fun home227() = shoot("home_227") { HomeScreen(links, {}, {}, {}, {}) }
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi") @Test fun remote227() = shoot("remote_227") { RemoteScreen(links) {} }
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi") @Test fun trackpad227() = shoot("trackpad_227") { TrackpadScreen(links) {} }
    @Config(qualifiers = "w192dp-h192dp-round-xhdpi") @Test fun settings192() = shoot("settings_192") { SettingsScreen(links, {}, {}, {}) }
    @Config(qualifiers = "w227dp-h227dp-round-xhdpi") @Test fun settings227() = shoot("settings_227") { SettingsScreen(links, {}, {}, {}) }
}
