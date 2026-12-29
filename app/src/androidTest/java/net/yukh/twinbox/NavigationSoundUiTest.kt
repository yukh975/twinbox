package net.yukh.twinbox

import android.media.AudioManager
import android.provider.Settings
import android.view.SoundEffectConstants
import android.view.View
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.data.*
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.photos.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class NavigationSoundUiTest {
    @get:Rule val compose = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val sounds = mutableListOf<Int>()
    private val ambient = TvAmbient { _, effect -> sounds += effect }

    private lateinit var root: View

    // Compose's virtual test clock is unrelated to KeyEvent.eventTime on a real remote.
    private fun remote(key: Key, ageMs: Long = 0) {
        compose.runOnIdle {
            val time = android.os.SystemClock.uptimeMillis() - ageMs
            for (action in listOf(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.ACTION_UP)) {
                root.rootView.dispatchKeyEvent(android.view.KeyEvent(time, time, action, key.nativeKeyCode, 0))
            }
        }
    }

    private fun host(content: @Composable () -> Unit) {
        compose.setContent {
            root = LocalView.current
            TvAmbientHost(ambient) {
                Box(Modifier.onPreviewKeyEvent { ambient.consume(it.nativeKeyEvent) }) { content() }
            }
        }
        compose.waitUntil(4000) { root.hasWindowFocus() }
    }

    @Test fun systemEffectsRespectDeviceAndViewSettings() {
        val enabled = Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, -1)
        org.junit.Assume.assumeTrue(enabled == 0 || enabled == 1)
        val directions = listOf(
            SoundEffectConstants.NAVIGATION_LEFT to AudioManager.FX_FOCUS_NAVIGATION_LEFT,
            SoundEffectConstants.NAVIGATION_RIGHT to AudioManager.FX_FOCUS_NAVIGATION_RIGHT,
            SoundEffectConstants.NAVIGATION_UP to AudioManager.FX_FOCUS_NAVIGATION_UP,
            SoundEffectConstants.NAVIGATION_DOWN to AudioManager.FX_FOCUS_NAVIGATION_DOWN,
        )
        compose.runOnIdle {
            val view = View(context)
            val played = mutableListOf<Pair<Int, Float>>()
            for (allow in listOf(true, false)) {
                view.isSoundEffectsEnabled = allow
                played.clear()
                for ((key, _) in directions) {
                    playNavigationSound(view, key) { _, effect, level -> played += effect to level }
                }
                val expected = if (allow && enabled == 1) directions.map { it.second to 0.68f } else emptyList()
                check(played == expected)
            }
        }
    }

    @Test fun preloadedDeviceClickPlaysAndReleases() {
        org.junit.Assume.assumeTrue(isTvContext(context))
        org.junit.Assume.assumeTrue(Settings.System.getInt(
            context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, -1) == 1)
        org.junit.Assume.assumeTrue(deviceNavigationClick() != null)
        val tick = compose.runOnIdle { NavigationTick() }
        try {
            compose.waitUntil(4000) { compose.runOnUiThread { tick.play() } }
            compose.runOnIdle {
                val view = View(context).apply { isSoundEffectsEnabled = true }
                playNavigationSound(view, SoundEffectConstants.NAVIGATION_DOWN, tick) { _, _, _ ->
                    error("Unexpected fallback after loading the device click")
                }
            }
        } finally {
            compose.runOnIdle { tick.close(); check(!tick.play()) }
        }
    }

    @Test fun soundsToggleFromGeneralSettings() {
        val repo = (context.applicationContext as TwinboxApp).repo
        val initial = repo.state.value.navigationSounds
        try {
            repo.setNavigationSounds(true)
            compose.setContent {
                root = LocalView.current
                val state by repo.state.collectAsState()
                val nav = androidx.navigation.compose.rememberNavController()
                TvAmbientHost(ambient, state.navigationSounds) {
                    Box(Modifier.onPreviewKeyEvent { ambient.consume(it.nativeKeyEvent) }) {
                        net.yukh.twinbox.ui.settings.SettingsDetail(
                            net.yukh.twinbox.ui.settings.SettingsPage.GENERAL, repo, nav, {}) {}
                    }
                }
            }
            val title = appText(R.string.navigation_sounds)
            if (!isTvContext(context)) {
                compose.onNodeWithText(title).assertDoesNotExist()
                return
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(title))
            val item = compose.onNodeWithText(title)
            item.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            item.assertIsFocused().assertIsOn().performKeyInput { pressKey(Key.DirectionCenter) }
            item.assertIsOff().assertIsFocused()
            compose.runOnIdle { check(!repo.state.value.navigationSounds); sounds.clear() }
            item.assertIsFocused()
            remote(Key.DirectionUp)
            compose.onNode(isFocused()).assertIsFocused()
            remote(Key.DirectionDown)
            compose.runOnIdle { check(sounds.isEmpty()) }
            item.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            item.assertIsOn().assertIsFocused()
            remote(Key.DirectionUp)
            compose.runOnIdle { check(sounds == listOf(SoundEffectConstants.NAVIGATION_UP)) }
        } finally { repo.setNavigationSounds(initial) }
    }

    @Test fun staleRemotePressStillMovesFocusSilently() {
        val start = FocusRequester()
        host {
            Column {
                PillButton("First", {}, focusRequester = start)
                PillButton("Second", {})
            }
        }
        compose.runOnIdle { start.requestFocus() }
        remote(Key.DirectionDown, ageMs = 200)
        compose.onNodeWithText("Second").assertIsFocused()
        compose.runOnIdle { check(sounds.isEmpty()) }
        remote(Key.DirectionUp)
        compose.onNodeWithText("First").assertIsFocused()
        compose.runOnIdle { check(sounds == listOf(SoundEffectConstants.NAVIGATION_UP)) }
    }

    @Test fun menuFilesAndPhotos() {
        val focus = FocusRequester()
        val photo = PhotoFile(Share("test","test","test"), SmbItem("a.jpg","a.jpg",false))
        val image = captureImage(context.cacheDir, "2001:09:24 15:20:00")
        val store = PhotoStore(context.cacheDir, stream = { image.inputStream() })
        host {
            Column {
                PillButton("Menu", {}, focusRequester = focus)
                FocusRow({}) { androidx.compose.material3.Text("Movie") }
                PhotoTile(store, photo, false, 8, Modifier, null, {}, {})
            }
        }
        compose.runOnIdle { focus.requestFocus() }
        compose.onNodeWithText("Menu").assertIsFocused()
        remote(Key.DirectionUp)
        compose.runOnIdle { check(sounds.isEmpty()) }
        compose.onNodeWithText("Menu").assertIsFocused()
        remote(Key.DirectionDown)
        android.os.SystemClock.sleep(65)
        compose.onNodeWithText("Movie").assertIsFocused()
        remote(Key.DirectionDown)
        android.os.SystemClock.sleep(65)
        compose.onNodeWithText("a.jpg").assertIsFocused()
        remote(Key.DirectionUp)
        compose.runOnIdle {
            check(sounds == listOf(SoundEffectConstants.NAVIGATION_DOWN, SoundEffectConstants.NAVIGATION_DOWN,
                SoundEffectConstants.NAVIGATION_UP)) { sounds.toString() }
        }
    }

    @Test fun playerControlsSilentUntilExit() {
        var inViewer by mutableStateOf(true)
        val focus = FocusRequester()
        host {
            if (inViewer) SilenceNavigation()
            Column {
                PillButton("A", {}, focusRequester = focus)
                PillButton("B", {})
            }
        }
        compose.runOnIdle { focus.requestFocus() }
        compose.onNodeWithText("A").assertIsFocused()
        remote(Key.DirectionDown)
        compose.onNodeWithText("B").assertIsFocused()
        compose.runOnIdle { check(sounds.isEmpty()); inViewer = false }
        compose.onNodeWithText("B").assertIsFocused()
        remote(Key.DirectionUp)
        compose.runOnIdle { check(sounds == listOf(SoundEffectConstants.NAVIGATION_UP)) }
    }

    @Test fun manualPhotosAreSilent() = photos(false)
    @Test fun automaticSlidesAreSilent() = photos(true)

    private fun photos(automatic: Boolean) {
        val repo = (context.applicationContext as TwinboxApp).repo
        val before = repo.state.value.photos
        val source = Share("fixture","test","fixture")
        val files = listOf("a.jpg","b.jpg").map { PhotoFile(source,SmbItem(it,it,false)) }
        val image = captureImage(context.cacheDir, "2001:09:24 15:20:00")
        val store = PhotoStore(context.cacheDir, stream = { image.inputStream() })
        val proxy = SmbProxy()
        val displayed = java.util.concurrent.CopyOnWriteArrayList<String>()
        try {
            repo.setPhotos(PhotoSettings(interval = 2, shuffle = false))
            host {
                PhotoViewer(repo,proxy,PhotoRequest(show = automatic),store,temporary=files,
                    onDisplayed={ displayed += it.path }) {}
            }
            fun waitFor(path: String) = compose.waitUntil(5000) { displayed.lastOrNull() == path }
            waitFor("a.jpg")
            if (automatic) {
                waitFor("b.jpg")
                compose.runOnIdle { check(sounds.isEmpty()) }
                return
            }
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionRight) }
            waitFor("b.jpg")
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
            waitFor("a.jpg")
            compose.runOnIdle {
                check(sounds.isEmpty()) { sounds.toString() }
            }
        } finally { repo.setPhotos(before); proxy.clear() }
    }
}
