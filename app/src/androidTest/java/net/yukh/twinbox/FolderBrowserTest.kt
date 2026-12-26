package net.yukh.twinbox

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import jcifs.smb.NtStatus
import jcifs.smb.SmbException
import java.net.SocketTimeoutException
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.photos.PhotoRequest
import net.yukh.twinbox.ui.smb.BrowserScreen
import org.junit.After
import org.junit.Rule
import org.junit.Test

class FolderBrowserTest {
    @get:Rule val compose = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val repo get() = (inst.targetContext.applicationContext as TwinboxApp).repo
    private val server = Server("browser-test", "browser.invalid")
    private val id = shareId(server.host, "Pictures")
    private val album = SmbItem("New album", "Family/New album", true)
    private var queue: net.yukh.twinbox.ui.player.VideoQueue? = null
    private var opened: PhotoRequest? = null
    private val original = repo.state.value.photos

    private var exited = false

    private fun browse(start: String, favorite: String? = null, local: Boolean = false, list: (String) -> List<SmbItem>) {
        repo.setPhotos(original.copy(shuffle = false, recursive = false))
        repo.rememberShare(server, "Pictures")
        val share = repo.state.value.shares.single { it.id == id }
        val source = if (local) share.copy(kind = ShareKind.TREE, host = "") else share
        compose.setContent {
            androidx.activity.compose.BackHandler { exited = true }
            BrowserScreen(repo, source, emptyList(), emptyMap(), emptySet(), SmbOrder.NAME, start, favorite,
                { opened = it }, { error("Not a video") }, { _, path -> list(path) }, onPlayAll = { queue = it })
        }
        compose.waitForIdle()
    }

    @After fun clean() {
        repo.setPhotos(original)
        repo.removeShare(id)
    }

    @Test fun videoMenuIncludesChildrenOnlyOnRequest() {
        browse("Family") { path ->
            when (path) {
                "Family" -> listOf(album)
                album.path -> listOf(SmbItem("nested", "$path/nested", true))
                album.path + "/nested" -> listOf(SmbItem("a.mp4", "$path/a.mp4", false))
                else -> error(path)
            }
        }
        val settings = repo.state.value
        compose.onNodeWithText(album.name).performTouchInput { longClick() }
        compose.onNodeWithText(appText(R.string.video_all)).performClick()
        compose.onNodeWithText(appText(R.string.play)).performClick()
        compose.waitUntil(5000) { compose.onAllNodesWithText(appText(R.string.video_none)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(appText(R.string.ph_recursive)).performClick()
        compose.onNodeWithText(appText(R.string.video_order)).performClick()
        compose.onNodeWithText(appText(R.string.ph_repeat)).performClick()
        compose.onNodeWithText(appText(R.string.play)).performClick()
        compose.waitUntil(5000) { queue != null }
        compose.runOnIdle {
            val q = checkNotNull(queue)
            check(q.shareId == id && q.current == album.path + "/nested/a.mp4")
            check(q.repeatAll && q.shuffle)
            check(repo.state.value.photos == settings.photos)
            check(repo.state.value.autoNext == settings.autoNext)
        }
    }

    @Test fun folderMenuStartsOnlyThatSubtree() {
        browse("Family") { listOf(album, SmbItem("Other", "Family/Other", true)) }
        compose.onNodeWithText(album.name).performTouchInput { longClick() }
        compose.onNodeWithText(appText(R.string.mark_as_watched)).assertExists()
        compose.onNodeWithText(appText(R.string.delete_folder_177)).assertExists()
        compose.onNodeWithText(appText(R.string.ph_show)).performClick()
        compose.onNodeWithText(appText(R.string.ph_recursive)).assertIsOn()
        compose.onNodeWithText(appText(R.string.ph_sequential)).assertExists()
        compose.onNodeWithText(appText(R.string.ph_play_order)).performClick()
        compose.waitForIdle()
        compose.onNodeWithText(appText(R.string.ph_random)).assertExists()
        compose.onNodeWithText(appText(R.string.play)).performClick()
        compose.runOnIdle {
            check(repo.state.value.photos.shuffle)
            check(opened == PhotoRequest(PhotoRef(id, album.path), show = true, recursive = true))
        }
    }

    @OptIn(ExperimentalTestApi::class)
    @Test fun remoteHoldThenOkSelectsShowWithoutOpeningFolder() {
        browse("Family") { listOf(album) }
        val row = compose.onNodeWithText(album.name)
        row.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        compose.waitForIdle()
        row.assertIsFocused()
        val ok = androidx.compose.ui.input.key.Key.DirectionCenter
        row.performKeyInput { keyDown(ok) }
        compose.mainClock.advanceTimeBy(1100)
        compose.onRoot().performKeyInput { keyUp(ok) }
        compose.onNodeWithText(appText(R.string.ph_show)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText(appText(R.string.play)).assertIsDisplayed()
        compose.runOnIdle { check(opened == null) }
    }

    @Test fun currentFolderWithoutPhotosIncludesAllChildren() {
        browse("Family") { listOf(album, SmbItem("Other", "Family/Other", true)) }
        compose.onNodeWithText(appText(R.string.ph_photos)).performClick()
        compose.onNodeWithText(appText(R.string.ph_show)).performClick()
        compose.onNodeWithText(appText(R.string.ph_recursive)).assertIsOn()
        compose.onNodeWithText(appText(R.string.play)).performClick()
        compose.runOnIdle {
            check(opened == PhotoRequest(PhotoRef(id, "Family"), show = true, recursive = true))
        }
    }

    @Test fun removedParentsRecoverAndSaveNearestFolder() {
        val visited = mutableListOf<String>()
        browse("Family/Old/Sub") { path ->
            visited += path
            if (path == "Family") listOf(album) else throw SmbException(NtStatus.NT_STATUS_OBJECT_PATH_NOT_FOUND, false)
        }
        compose.onNodeWithText(album.name).assertIsDisplayed()
        compose.runOnIdle {
            check(visited == listOf("Family/Old/Sub", "Family/Old", "Family"))
            check(repo.state.value.smbStartPath(id) == "Family")
        }
    }

    @Test fun backToRootDoesNotResetFavorite() {
        repo.toggleFavorite(id)
        repo.rememberPosition(null, id, "Separate", "")
        browse("Family/Old") { path ->
            when (path) {
                "Family/Old" -> emptyList()
                "Family" -> listOf(SmbItem("Old", "Family/Old", true))
                else -> listOf(SmbItem("Family", "Family", true))
            }
        }
        compose.onNode(hasText(appText(R.string.up)) and hasClickAction()).performClick()
        compose.onNodeWithText("Old").assertIsDisplayed()
        check(repo.state.value.smbStartPath(id) == "Family")
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        // The system's back callback is delivered asynchronously on recent Android versions.
        compose.waitUntil(5000) { repo.state.value.smbStartPath(id).isEmpty() }
        compose.onNodeWithText("Family").assertIsDisplayed()
        compose.runOnIdle {
            val saved = repo.state.value
            check(saved.smbStartPath(id) == "")
            check(saved.favoriteStartPath(id, "") == "Separate")
            check(saved.lastShareId == id && saved.lastPath == "")
        }
    }

    @Test fun favoriteRemembersParentInsteadOfExitedSubfolder() {
        repo.toggleFavorite(favoriteKey(id, "Family"))
        repo.rememberPosition(null, id, "Family/Direct")
        check(repo.state.value.favoriteStartPath(id, "Family") == "Family")
        browse("Family/Old", "Family") { path ->
            if (path == "Family") listOf(album) else emptyList()
        }
        check(repo.state.value.favoriteStartPath(id, "Family") == "Family/Old")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        compose.onNodeWithText(album.name).assertIsDisplayed()
        check(repo.state.value.favoriteStartPath(id, "Family") == "Family")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        compose.runOnIdle {
            check(exited)
            check(repo.state.value.smbStartPath(id) == "Family/Direct")
        }
    }

    @Test fun deviceFolderSavesRootAfterBack() {
        browse("Camera", local = true) { path ->
            if (path.isEmpty()) listOf(SmbItem("Camera", "Camera", true)) else emptyList()
        }
        check(repo.state.value.smbStartPath(id) == "Camera")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        compose.onNodeWithText("Camera").assertIsDisplayed()
        check(repo.state.value.smbStartPath(id).isEmpty())
    }

    @Test fun networkErrorPreservesPathUntilExplicitBack() {
        repo.rememberPosition(null, id, "Family/Old")
        browse("Family/Old") { path ->
            if (path == "Family") listOf(album) else throw SocketTimeoutException()
        }
        compose.onNodeWithText(appText(R.string.retry)).assertIsDisplayed()
        check(repo.state.value.smbStartPath(id) == "Family/Old")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        compose.onNodeWithText(album.name).assertIsDisplayed()
        compose.runOnIdle { check(repo.state.value.smbStartPath(id) == "Family") }
    }
}
