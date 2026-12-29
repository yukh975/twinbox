package net.yukh.twinbox

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.home.HomeScreen
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.photos.*
import org.junit.Rule
import org.junit.Test

class SlideShowTest {
    @get:Rule val compose = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()

    @Test fun settingsToggleEachOrderIndependently() {
        val repo = (inst.targetContext.applicationContext as TwinboxApp).repo
        val before = repo.state.value.photos
        try {
            repo.setPhotos(PhotoSettings())
            compose.setContent { PhotoSettingsScreen(repo) {} }
            fun setting(label: Int): SemanticsNodeInteraction {
                val text = appText(label)
                compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(text))
                return compose.onNodeWithText(text).performScrollTo().assertIsDisplayed()
            }
            setting(R.string.ph_frame_shuffle).assertIsOn().performClick().assertIsOff()
            setting(R.string.ph_shuffle).assertIsOff().performClick().assertIsOn()
            setting(R.string.ph_frame_shuffle).assertIsOff()
            compose.runOnIdle { check(repo.state.value.photos.shuffle && !repo.state.value.photos.frameShuffle) }
        } finally {
            repo.setPhotos(before)
        }
    }

    @Test fun homeFrameStartsWithOnePressAndReturnsToItsTile() {
        val context = inst.targetContext
        val repo = (context.applicationContext as TwinboxApp).repo
        val before = repo.state.value.photos
        val server = Server("test", "home-frame.invalid")
        val folder = PhotoRef(shareId(server.host, "photos"), "Frame")
        val image = captureImage(context.cacheDir, "2001:09:24 15:20:00", gps = false, xmp = false)
        val store = PhotoStore(context.cacheDir.resolve("home-frame"), { _, path ->
            when (path) {
                "Frame" -> listOf(SmbItem("nested", "Frame/nested", true))
                "Frame/nested" -> listOf(SmbItem("frame.jpg", "Frame/nested/frame.jpg", false, image.size.toLong()))
                else -> emptyList()
            }
        }, { image.inputStream() })
        val proxy = SmbProxy()
        val hidden = HomeSection.FRAME in repo.state.value.hiddenSections
        try {
            repo.rememberShare(server, "photos")
            if (hidden) repo.toggleSection(HomeSection.FRAME)
            repo.setPhotos(PhotoSettings(filename = true, recursive = true))
            lateinit var request: PhotoRequest
            compose.setContent {
                val nav = rememberNavController()
                NavHost(nav, startDestination = "home") {
                    composable("home") {
                        HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {}, onLinkConsumed = {}, onImported = {},
                            onResumeFile = { _, _ -> }, onFrame = { request = it; nav.navigate("viewer") })
                    }
                    composable("viewer") { PhotoViewer(repo, proxy, request, store) { nav.popBackStack() } }
                }
            }
            val tile = compose.onNodeWithTag("section-frame")
            tile.assertDoesNotExist()
            compose.runOnIdle { repo.setPhotos(repo.state.value.photos.copy(frame = folder)) }
            tile.assertExists()
            compose.runOnIdle { repo.toggleSection(HomeSection.FRAME) }
            tile.assertDoesNotExist()
            compose.runOnIdle { repo.toggleSection(HomeSection.FRAME) }
            tile.performScrollTo().assertIsDisplayed()
            if (isTvContext(context)) {
                tile.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
                tile.assertIsFocused()
                inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
            } else tile.performTouchInput { click() }
            compose.waitUntil(8000) { compose.onAllNodesWithText("frame.jpg").fetchSemanticsNodes().isNotEmpty() }
            check(request == PhotoRequest(folder, show = true, recursive = true, launch = PhotoLaunch.FRAME))
            if (isTvContext(context)) inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
            else {
                compose.onRoot().performTouchInput { click(center) }
                compose.mainClock.advanceTimeBy(500)
                compose.onNodeWithContentDescription(appText(R.string.ph_photos)).performClick()
            }
            compose.onNodeWithText(appText(R.string.ph_random)).assertExists()
            compose.onNodeWithText(appText(R.string.ph_play_order)).performClick()
            compose.waitForIdle()
            check(!repo.state.value.photos.frameShuffle && !repo.state.value.photos.shuffle)
            check(!repo.state.value.photos.autoFrame)
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
            compose.waitForIdle()
            tile.assertIsDisplayed()
            if (isTvContext(context)) tile.assertIsFocused()
        } finally {
            if ((HomeSection.FRAME in repo.state.value.hiddenSections) != hidden) repo.toggleSection(HomeSection.FRAME)
            repo.setPhotos(before)
            repo.removeShare(folder.shareId)
        }
    }

    @Test fun captureCaptionShowsTimeAndOptionalPlace() {
        val context = inst.targetContext
        val repo = (context.applicationContext as TwinboxApp).repo
        val before = repo.state.value.photos
        val server = Server("test", "photo-caption.invalid")
        val folder = PhotoRef(shareId(server.host, "photos"), "")
        val bytes = captureImage(context.cacheDir, "2001:09:24 15:20:00", gps = true, xmp = true)
        val item = SmbItem("test.jpg", "test.jpg", false, bytes.size.toLong())
        val store = PhotoStore(context.cacheDir, { _, _ -> listOf(item) }, { bytes.inputStream() })
        val proxy = SmbProxy()
        repo.rememberShare(server, "photos")
        try {
            repo.setPhotos(PhotoSettings(date = true, location = true))
            lateinit var window: android.view.View
            compose.setContent {
                window = androidx.compose.ui.platform.LocalView.current.rootView
                PhotoViewer(repo, proxy, PhotoRequest(folder), store) {}
            }
            compose.waitUntil(8000) {
                compose.onAllNodesWithText("15:20:00", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            val label = compose.onNodeWithText("Paris, France", substring = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInWindow
            compose.runOnIdle {
                val bottom = window.height - androidx.core.view.ViewCompat.getRootWindowInsets(window)!!
                    .getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom
                check(label.bottom <= bottom && label.top > bottom * 0.75f) { "$label, safe bottom $bottom" }
            }
            compose.runOnIdle { repo.setPhotos(repo.state.value.photos.copy(location = false)) }
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Paris", substring = true).fetchSemanticsNodes().isEmpty()
            }
            compose.onNodeWithText("15:20:00", substring = true).assertIsDisplayed()
            if (net.yukh.twinbox.ui.common.isTvContext(context)) inst.sendKeyDownUpSync(KeyEvent.KEYCODE_INFO)
            else compose.onNodeWithContentDescription(appText(R.string.ph_info)).performClick()
            compose.onNodeWithText("48.1250°, -1.2500°", substring = true).assertIsDisplayed()
        } finally {
            repo.setPhotos(before)
            repo.removeShare(folder.shareId)
        }
    }

    @Test fun visiblePause() = runShow(true)
    @Test fun autoFrame() = runShow(false, automatic = true)
    @Test fun hiddenPause() = runShow(false)

    @Test fun photoDoubleTap() = runShow(true, show = false, closeByTouch = true)
    @Test fun zoomedPhotoDoubleTap() = runShow(true, show = false, closeByTouch = true, zoomFirst = true)
    @Test fun slideDoubleTap() = runShow(true, closeByTouch = true)
    @Test fun pausedDoubleTap() = runShow(true, closeByTouch = true, pauseFirst = true)

    private fun runShow(
        icon: Boolean,
        show: Boolean = true,
        closeByTouch: Boolean = false,
        pauseFirst: Boolean = false,
        zoomFirst: Boolean = false,
        automatic: Boolean = false,
    ) {
        val context = inst.targetContext
        if (closeByTouch) org.junit.Assume.assumeFalse(net.yukh.twinbox.ui.common.isTvContext(context))
        val repo = (context.applicationContext as TwinboxApp).repo
        val before = repo.state.value.photos
        val server = Server("test", "fixture.invalid")
        repo.rememberShare(server, "photos")
        val folder = PhotoRef(shareId(server.host, "photos"), "")
        val image = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        fun entry(name: String) = SmbItem(name.substringAfterLast('/'), name, false, image.size.toLong())
        val store = PhotoStore(context.cacheDir.resolve("fixture"), { _, path ->
            if (path.isEmpty()) listOf(entry("a.png"), entry("broken.png"), SmbItem("nested","nested",true))
            else listOf(entry("nested/c.png"))
        }, { if (it.item.name == "broken.png") byteArrayOf().inputStream() else image.inputStream() })
        try {
            repo.setPhotos(PhotoSettings(filename = true, pauseIcon = icon, interval = 30, frameShuffle = !automatic))
            val share = repo.state.value.shares.first { it.id == folder.shareId }
            runBlocking {
                val file = PhotoFile(share, entry("a.png"))
                check(store.thumbnail(file, 8)?.width == 100)
                check(store.thumbnail(file, 8)?.height == 50)
                store.clear()
            }
            val request = PhotoRequest(folder, show = show, recursive = true,
                launch = if (automatic) PhotoLaunch.AUTO_FRAME else PhotoLaunch.STANDARD)
            val proxy = SmbProxy()
            var exits = 0
            lateinit var screen: android.view.View
            compose.setContent {
                screen = androidx.compose.ui.platform.LocalView.current
                PhotoViewer(repo, proxy, request, store) {
                check(closeByTouch) { "Unexpected exit" }
                exits++
            } }
            fun waitFor(name: String) = compose.waitUntil(5000) {
                compose.onAllNodesWithText(name).fetchSemanticsNodes().isNotEmpty()
            }
            fun press(n: Int) { inst.sendKeyDownUpSync(n); compose.waitForIdle() }
            val pause = compose.onNodeWithContentDescription(appText(R.string.pause))
            waitFor("a.png")
            val touch = !net.yukh.twinbox.ui.common.isTvContext(context)
            compose.runOnIdle { check(screen.keepScreenOn == (show && (!automatic || touch))) }
            fun toggle() {
                if (touch) {
                    compose.onRoot().performTouchInput { click(center) }
                    compose.mainClock.advanceTimeBy(500)
                } else press(KeyEvent.KEYCODE_DPAD_CENTER)
            }
            if (closeByTouch) {
                if (zoomFirst) {
                    compose.onRoot().performTouchInput {
                        val offset = androidx.compose.ui.geometry.Offset(width / 10f, 0f)
                        pinch(center - offset, center - offset * 3f, center + offset, center + offset * 3f)
                    }
                    compose.mainClock.advanceTimeBy(500)
                    compose.onNodeWithText("a.png").assertIsDisplayed()
                    check(exits == 0)
                }
                if (pauseFirst) {
                    toggle()
                    pause.assertIsDisplayed()
                }
                compose.onRoot().performTouchInput { doubleClick(center) }
                compose.runOnIdle { check(exits == 1) { "Expected one exit, got $exits" } }
                return
            }
            toggle()
            compose.runOnIdle { check(!screen.keepScreenOn) }
            if (icon) pause.assertIsDisplayed() else pause.assertDoesNotExist()
            if (icon) {
                repeat(2) { i ->
                    if (touch) compose.onNodeWithContentDescription(appText(R.string.ph_photos)).performClick()
                    else press(KeyEvent.KEYCODE_DPAD_DOWN)
                    compose.onNodeWithText(appText(if (i == 0) R.string.ph_sequential else R.string.ph_random)).assertExists()
                    compose.onNodeWithText(appText(R.string.ph_play_order)).performClick()
                    compose.waitForIdle()
                    check(repo.state.value.photos.shuffle == (i == 0))
                    check(repo.state.value.photos.frameShuffle)
                    if (touch) compose.onNodeWithContentDescription(appText(R.string.ph_photos)).performClick()
                    else press(KeyEvent.KEYCODE_DPAD_DOWN)
                    compose.onNodeWithText(appText(R.string.ph_repeat)).performClick()
                    compose.waitForIdle()
                    check(repo.state.value.photos.repeat == (i == 1))
                    pause.assertIsDisplayed()
                    compose.onNodeWithText("a.png").assertIsDisplayed()
                }
            }
            if (touch) compose.onRoot().performTouchInput { swipeLeft() }
            else press(KeyEvent.KEYCODE_DPAD_RIGHT)
            waitFor("c.png")
            compose.mainClock.advanceTimeBy(32000)
            compose.onNodeWithText("c.png").assertIsDisplayed()
            if (icon) pause.assertIsDisplayed() else pause.assertDoesNotExist()
            toggle()
            compose.runOnIdle { check(screen.keepScreenOn) }
            pause.assertDoesNotExist()
            compose.mainClock.advanceTimeBy(20000)
            compose.onNodeWithText("c.png").assertIsDisplayed()
            compose.mainClock.advanceTimeBy(11000)
            waitFor("a.png")
        } finally {
            repo.setPhotos(before)
            repo.removeShare(folder.shareId)
        }
    }
}
