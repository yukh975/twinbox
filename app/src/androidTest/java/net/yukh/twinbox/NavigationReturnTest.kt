package net.yukh.twinbox

import android.view.SurfaceView
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import android.graphics.BitmapFactory
import net.yukh.twinbox.data.PrefsStore
import net.yukh.twinbox.data.ResumePreviewCache
import kotlinx.coroutines.runBlocking
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.home.HomeScreen
import net.yukh.twinbox.ui.player.ResumePreview
import net.yukh.twinbox.ui.smb.ServerListScreen
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class NavigationReturnTest {
    @get:Rule val compose = createComposeRule()
    private val repo = (InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TwinboxApp).repo

    @Test fun cancelCodeEntryRestoresRestoreButton() {
        compose.setContent {
            val manager = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.LaunchedEffect(manager) {
                manager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            }
            net.yukh.twinbox.ui.settings.BackupScreen(repo) {}
        }
        val restore = compose.onNodeWithText(appText(R.string.restore_with_a_code))
        restore.performSemanticsAction(SemanticsActions.RequestFocus)
        restore.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.onNodeWithText(appText(R.string.cancel)).performClick()
        compose.waitForIdle()
        restore.assertIsFocused()
        restore.performClick()
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        restore.assertIsDisplayed().assertIsFocused()
    }

    @Test fun serverReturnsToSelectedIdEvenAfterReordering() {
        val servers = List(12) {
            Thread.sleep(3)
            repo.addServer("test-$it.invalid", "", "", "", "Server $it")
        }
        lateinit var nav: NavHostController
        try {
            compose.setContent {
                val manager = androidx.compose.ui.platform.LocalInputModeManager.current
                androidx.compose.runtime.LaunchedEffect(manager) {
                    manager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
                }
                nav = rememberNavController()
                NavHost(nav, startDestination = "servers") {
                    composable("servers") { ServerListScreen(repo) { nav.navigate("child") } }
                    composable("child") { Text("child") }
                }
            }
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText("Server 2"))
            val row = compose.onNodeWithText("Server 2")
            row.performSemanticsAction(SemanticsActions.RequestFocus)
            row.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.onNodeWithText("child").assertIsDisplayed()
            compose.runOnIdle {
                repo.touchServer(servers[2].id)
                nav.popBackStack()
            }
            compose.waitForIdle()
            row.assertIsDisplayed().assertIsFocused()
        } finally { servers.forEach { repo.removeServer(it.id) } }
    }

    @Test fun hidingResumeShortcutKeepsPositionAndDoesNotHideTheNextVideo() {
        val server = repo.addServer("hide.invalid", "", "", "")
        try {
            repo.rememberShare(server, "Movies")
            val id = net.yukh.twinbox.data.shareId(server.host, "Movies")
            val session = repo.beginFilePlayback()
            val card = checkNotNull(repo.saveResume(id, "episode.mkv", 45000, session))
            compose.setContent {
                HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {}, onLinkConsumed = {}, onImported = {},
                    onResumeFile = { _, _ -> error("Hide must not launch the file") })
            }
            compose.waitUntil(5000) {
                compose.onAllNodes(hasTestTag("section-tv") and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("episode.mkv").performScrollTo()
                .performSemanticsAction(SemanticsActions.RequestFocus)
                .performKeyInput { pressKey(Key.DirectionRight) }
            val hide = compose.onNodeWithContentDescription(appText(R.string.hide_resume_card))
            val file = compose.onNodeWithText("episode.mkv")
            val target = hide.assertIsFocused().fetchSemanticsNode().boundsInRoot
            val bounds = file.fetchSemanticsNode().boundsInRoot
            check(target.top == bounds.top && target.right == bounds.right)
            hide.performKeyInput { pressKey(Key.DirectionLeft) }
            file.assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            hide.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.waitForIdle()
            compose.onNodeWithText(appText(R.string.continue_watching)).assertDoesNotExist()
            compose.onNode(isFocused()).assertIsDisplayed()
            check(repo.saveResume(id, "episode.mkv", 45100, session) == null)
            val saved = PrefsStore(InstrumentationRegistry.getInstrumentation().targetContext).load()
            check(saved.resumeCard == null && saved.resume[card.key] == 45000L)
            val next = repo.saveResume(id, "next.mkv", 12000, repo.beginFilePlayback())
            repo.dismissResumeCard(card)
            check(next != null && repo.state.value.resumeCard == next)
            compose.onNodeWithText("next.mkv").assertExists()
            hide.performScrollTo().performTouchInput { click() }
            compose.onNodeWithText("next.mkv").assertDoesNotExist()
            check(repo.resumePosition(id, "next.mkv") == 12000L)
        } finally { repo.removeServer(server.id) }
    }

    @Test fun homeShowsOnlyMostRecentUnfinishedVideoWithFullFolder() {
        val server = repo.addServer("nas.invalid", "", "", "")
        try {
            repo.rememberShare(server, "Movies")
            val id = net.yukh.twinbox.data.shareId(server.host, "Movies")
            val first = repo.beginFilePlayback()
            repo.saveResume(id, "old/movie.mp4", 1000, first)
            val second = repo.beginFilePlayback()
            repo.saveResume(id, "Series/Season 2/01.mkv", 2000, second)
            compose.setContent {
                HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {}, onLinkConsumed = {}, onImported = {},
                    onResumeFile = { _, _ -> })
            }
            compose.onNodeWithText("01.mkv").assertExists()
            compose.onNodeWithText("nas.invalid/Movies/Series/Season 2").assertExists()
            compose.onNodeWithText("movie.mp4").assertDoesNotExist()
            val audio = repo.beginFilePlayback()
            compose.waitForIdle()
            compose.onNodeWithText(appText(R.string.continue_watching)).assertDoesNotExist()
            repo.saveResume(id, "music.mp3", 3000, audio)
            repo.saveResume(id, "old/movie.mp4", 4000, first)
            check(repo.state.value.resumeCard == null)
            check(repo.resumePosition(id, "old/movie.mp4") == 1000L)
            check(repo.resumePosition(id, "Series/Season 2/01.mkv") == 2000L)
            repo.saveResume(id, "Series/Season 2/01.mkv", 5000, repo.beginFilePlayback())
            repo.markWatched(id, "Series/Season 2/01.mkv")
            check(repo.state.value.resumeCard == null)
            check(repo.resumePosition(id, "old/movie.mp4") == 1000L)
        } finally { repo.removeServer(server.id) }
    }

    @Test fun previewCopiesVideoSurfaceAndKeepsOnlyOneSmallImage() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TwinboxApp
        val server = repo.addServer("frame.invalid", "", "", "")
        repo.rememberShare(server, "Movies")
        val id = net.yukh.twinbox.data.shareId(server.host, "Movies")
        val session = repo.beginFilePlayback()
        val card = checkNotNull(repo.saveResume(id, "test.mkv", 2000, session))
        lateinit var view: SurfaceView
        compose.setContent {
            androidx.compose.ui.viewinterop.AndroidView(factory = { SurfaceView(it).also { v -> view = v } },
                modifier = androidx.compose.ui.Modifier.fillMaxSize())
        }
        try {
            compose.waitUntil(5000) { view.width > 0 && view.holder.surface.isValid }
            compose.runOnIdle {
                val canvas = view.holder.lockCanvas()
                canvas.drawColor(android.graphics.Color.RED)
                view.holder.unlockCanvasAndPost(canvas)
                ResumePreview(repo.previews).apply { surface = view }.save(card)
            }
            compose.waitUntil(5000) { repo.previews.file.value != null }
            // A second save after the surface has detached cannot capture another frame.
            check(repo.saveResume(id, "test.mkv", 2080, session) == card)
            check(repo.previews.file.value?.isFile == true)
            val restored = PrefsStore(app).load()
            check(restored.resumeCard == card)
            val reopened = ResumePreviewCache(app.cacheDir, app.appScope, restored.resumeCard)
            compose.waitUntil(5000) { reopened.file.value != null }
            val path = checkNotNull(reopened.file.value)
            val image = BitmapFactory.decodeFile(path.absolutePath)
            check(image.width <= 320 && image.height <= 180)
            check(android.graphics.Color.red(image.getPixel(1, 1)) > 230)
            repo.beginFilePlayback()
            compose.waitUntil(5000) { !path.exists() }
            runBlocking { repo.previews.save(card, image).join() }
            check(!path.exists() && repo.previews.file.value == null)
            check(PrefsStore(app).load().resumeCard == null)
            check(repo.resumePosition(id, "test.mkv") == 2080L)
        } finally { repo.removeServer(server.id) }
    }
}
