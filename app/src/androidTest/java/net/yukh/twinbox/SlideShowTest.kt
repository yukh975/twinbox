package net.yukh.twinbox

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.ui.test.*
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
            repo.setPhotos(PhotoSettings(filename = true, pauseIcon = icon, interval = 30))
            val share = repo.state.value.shares.first { it.id == folder.shareId }
            runBlocking {
                val file = PhotoFile(share, entry("a.png"))
                check(store.thumbnail(file, 8)?.width == 100)
                check(store.thumbnail(file, 8)?.height == 50)
                store.clear()
            }
            val request = PhotoRequest(folder, show = show, recursive = true, automatic = automatic)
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
