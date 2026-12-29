package net.yukh.twinbox

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.photos.*
import net.yukh.twinbox.ui.player.JumpDialog
import net.yukh.twinbox.ui.smb.SearchDialog
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class ChosenUiTest {
    @get:Rule val compose = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val context get() = inst.targetContext
    private val repo get() = (context.applicationContext as TwinboxApp).repo

    @Test fun mixedFolderIsOptIn() = runBlocking {
        val share = Share("fixture", "fixture", "fixture")
        val store = PhotoStore(context.cacheDir, listing = { _, _ ->
            listOf("a.jpg", "b.mp4", "c.png", "d.mp3").map { SmbItem(it, it, false) }
        })
        val folder = PhotoRef(share.id, "")
        val state = AppState(shares = listOf(share))
        check(store.collect(state, folder, null, false).map { it.item.name } == listOf("a.jpg","c.png"))
        check(store.collect(state, folder, null, false, true).map { it.item.name } == listOf("a.jpg","b.mp4","c.png"))
    }

    @Test fun photoClipPhotoAdvances() {
        val old = repo.state.value.photos
        val proxy = SmbProxy()
        val source = Share("fixture","test","fixture")
        val image = captureImage(context.cacheDir, "2001:09:24 15:20:00")
        val store = PhotoStore(context.cacheDir, stream = { image.inputStream() })
        val files = listOf("a.jpg", "b.mp4", "c.jpg").map { PhotoFile(source, SmbItem(it,it,false)) }
        val video = inst.context.assets.open("intro.mp4").use { it.readBytes() }
        val shown = CopyOnWriteArrayList<String>()
        try {
            repo.setPhotos(PhotoSettings(interval=2, filename=true, includeClips=true, repeat=false))
            compose.setContent {
                PhotoViewer(repo, proxy, PhotoRequest(show=true), store, temporary=files,
                    clipSource={ proxy.urlFor("b.mp4", { video.size.toLong() }) { offset ->
                        video.inputStream(offset.toInt(),video.size-offset.toInt()) } },
                    onDisplayed={ shown.add(it.path) }) {}
            }
            compose.waitUntil(25000) { "c.jpg" in shown }
            check(shown.distinct() == listOf("a.jpg","b.mp4","c.jpg")) { shown.toString() }
        } finally { repo.setPhotos(old); proxy.clear() }
    }

    @OptIn(ExperimentalTestApi::class)
    private fun startEditing() {
        // The dialog may receive Android window focus after Compose has focused the field.
        val field = isFocused() and SemanticsMatcher.keyIsDefined(SemanticsProperties.TextSelectionRange)
        compose.waitUntil(3000) { compose.onAllNodes(field).fetchSemanticsNodes().size == 1 }
        compose.onNode(field).performKeyInput { pressKey(Key.DirectionCenter) }
        compose.waitUntil(3000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().size == 1 }
        compose.onNode(hasSetTextAction()).assertIsFocused()
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun timeDialog() {
        var chosen = -1L
        compose.setContent { JumpDialog(7200000, {}) { chosen = it } }
        val fields = compose.onAllNodes(hasSetTextAction())
        if (isTvContext(context)) startEditing() else fields.assertCountEquals(3)
        fields[0].performTextInput("1")
        val go = compose.onNodeWithText(appText(R.string.jump_go))
        if (isTvContext(context)) {
            compose.waitForIdle()
            go.assertIsEnabled()
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            go.assertIsFocused()
            compose.runOnIdle { check(chosen == -1L) }
            go.performKeyInput { pressKey(Key.DirectionCenter) }
        } else go.performScrollTo().performClick()
        compose.runOnIdle { check(chosen == 3600000L) }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun downFromMinutesAndSeconds() {
        org.junit.Assume.assumeTrue(isTvContext(context))
        var chosen = -1L
        compose.setContent { JumpDialog(7200000, {}) { chosen = it } }
        val fields = compose.onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.TextSelectionRange))
        val go = compose.onNodeWithText(appText(R.string.jump_go))
        for ((index, digits) in listOf(1 to "01", 2 to "30")) {
            fields[index].performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
            startEditing()
            fields[index].performTextInput(digits)
            go.assertIsEnabled()
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            go.assertIsFocused()
            compose.onAllNodes(hasSetTextAction()).assertCountEquals(0)
            compose.runOnIdle { check(chosen == -1L) }
        }
        go.performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { check(chosen == 90000L) }
    }

    @Test fun findNested() {
        var picked = ""
        compose.setContent {
            SearchDialog("", { dir -> if (dir.isEmpty()) listOf(SmbItem("folder","folder",true))
                else listOf(SmbItem("target.mp4","folder/target.mp4",false)) }, {}) { picked = it.path }
        }
        if (isTvContext(context)) startEditing()
        compose.onNode(hasSetTextAction()).performTextInput("Targ")
        compose.onNodeWithText(appText(R.string.find_go)).performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText("target.mp4").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("target.mp4").performClick()
        compose.runOnIdle { check(picked == "folder/target.mp4") }
    }

    @Test fun scheduleAndCancel() {
        val at = System.currentTimeMillis()+3600000L
        val reminder = Reminder("fixture", "science", at, at+3600000L)
        inst.runOnMainSync {
            try {
                Reminders.change(context,reminder,true)
                check(Reminders.contains(context,reminder))
                Reminders.refresh(context)
                check(Reminders.contains(context,reminder))
            } finally { Reminders.change(context,reminder,false) }
            check(!Reminders.contains(context,reminder))
        }
    }
}
