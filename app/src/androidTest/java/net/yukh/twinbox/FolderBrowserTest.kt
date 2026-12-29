package net.yukh.twinbox

import android.view.KeyEvent
import androidx.compose.ui.test.*
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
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

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun browse(start: String, favorite: String? = null, local: Boolean = false,
                       remote: Boolean = false, list: (String) -> List<SmbItem>) {
        repo.setPhotos(original.copy(shuffle = false, recursive = false))
        repo.rememberShare(server, "Pictures")
        val share = repo.state.value.shares.single { it.id == id }
        val source = if (local) share.copy(kind = ShareKind.TREE, host = "") else share
        compose.setContent {
            if (remote) {
                val input = LocalInputModeManager.current
                LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            }
            androidx.activity.compose.BackHandler { exited = true }
            val current = repo.state.collectAsState().value
            BrowserScreen(repo, source, emptyList(), current.resume, current.watched, SmbOrder.NAME, start, favorite,
                { opened = it }, { error("Not a video") }, { _, path -> list(path) }, onPlayAll = { queue = it })
        }
        compose.waitForIdle()
    }

    @After fun clean() {
        repo.setPhotos(original)
        repo.folderLayout(PhotoRef(id, "Family").key, null)
        repo.setSmbWatched(id, "Show", emptySet(), false)
        repo.removeShare(id)
    }

    private fun pictures(n: Int) = (1..n).map { SmbItem("image$it.jpg", "Family/image$it.jpg", false) }

    @Test fun smbGridAndOrderInheritIndependentlyAndOnlyViewControlsLayout() {
        val folder = PhotoRef(id, "Family").key
        browse("Family") { pictures(3) }
        compose.runOnIdle { repo.setPhotos(original.copy(grid = true, order = PhotoOrder.MODIFIED)) }
        val view = compose.onNodeWithText(appText(R.string.folder_controls))
        val photos = compose.onNodeWithText(appText(R.string.ph_photos))
        val gap = photos.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.left -
            view.assertIsDisplayed().fetchSemanticsNode().boundsInRoot.right
        check(gap >= 10 * inst.targetContext.resources.displayMetrics.density) { "Buttons too close: $gap" }
        photos.performClick()
        compose.onNodeWithText(appText(R.string.ph_show)).assertIsDisplayed()
        compose.onNodeWithText(appText(R.string.ph_grid)).assertDoesNotExist()
        compose.onNodeWithText(appText(R.string.ph_list)).assertDoesNotExist()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        view.performClick()
        val grid = compose.onNodeWithText(appText(R.string.grid_media))
        grid.assertIsOn().performClick()
        compose.waitUntil(5000) { repo.state.value.folderLayouts[folder] == FolderLayout(grid = false) }
        compose.onNodeWithText(appText(R.string.sort_modified_asc), substring = true).performClick()
        compose.onNodeWithText(appText(R.string.sort_taken)).performScrollTo().performClick()
        compose.waitUntil(5000) { repo.state.value.folderLayouts[folder] == FolderLayout(SmbOrder.TAKEN, false) }
        compose.onNodeWithText(appText(R.string.folder_reset)).performScrollTo().performClick()
        compose.waitUntil(5000) { folder !in repo.state.value.folderLayouts }
        view.performClick()
        grid.assertIsOn()
        compose.onNodeWithText(appText(R.string.smb_sort)).performClick()
        compose.onNodeWithText(appText(R.string.sort_size)).performScrollTo().performClick()
        compose.waitUntil(5000) { repo.state.value.folderLayouts[folder] == FolderLayout(order = SmbOrder.SIZE) }
        compose.runOnIdle { repo.setPhotos(original.copy(grid = false)) }
        grid.assertIsOff()
    }

    @Test fun videoOnlyShareStartsInListModeEvenWithPhotoGrid() {
        browse("Family") { listOf(SmbItem("A.mp4", "Family/A.mp4", false)) }
        compose.runOnIdle { repo.setPhotos(original.copy(grid = true)) }
        compose.onNodeWithText(appText(R.string.folder_controls)).performClick()
        compose.onNodeWithText(appText(R.string.grid_media)).assertIsOff()
    }

    @Test fun remoteFromFolderStarToBothHeaderButtonsAndBack() {
        val folders = (1..80).map { SmbItem("Album $it", "Family/Album $it", true) }
        browse("Family", remote = true) { folders }
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(44)
        val row = compose.onNodeWithText("Album 45")
        row.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        row.assertIsFocused()
        val key = favoriteKey(id, folders[44].path)
        fun right() { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT); compose.waitForIdle() }
        right()
        compose.onNode(isFocused() and hasContentDescription(appText(R.string.add_to_favorites))).assertExists()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.waitUntil(3000) { key in repo.state.value.favorites }
        right()
        compose.onNodeWithText(appText(R.string.folder_controls)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        row.assertIsFocused()
        right()
        right()
        right()
        compose.onNodeWithText(appText(R.string.ph_photos)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText(appText(R.string.ph_show)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText(appText(R.string.ph_photos)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        row.assertIsFocused()
    }

    @Test fun resetPhotoPositionOnlyInThisFolderAndReopenAtTop() {
        val folder = PhotoRef(id, "Family")
        val previous = PhotoRef(id, "Family/image45.jpg")
        val other = PhotoRef(id, "Other/image6.jpg")
        val slides = "folder:false:" + folder.key
        repo.rememberShare(server, "Pictures")
        repo.rememberPhoto(previous, slides)
        repo.rememberPhoto(other)
        repo.folderLayout(folder.key, FolderLayout(grid = false))
        browse("Family", remote = true) { if (it == "Family") pictures(80) else listOf(SmbItem("Family", "Family", true)) }
        compose.onNodeWithText("image45.jpg").assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText(appText(R.string.folder_controls)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_CENTER)
        compose.onNodeWithText(appText(R.string.ph_position)).performScrollTo().performClick()
        compose.onNodeWithText(appText(R.string.ph_from_start)).performScrollTo().performClick()
        val first = compose.onNodeWithText("image1.jpg")
        first.assertIsDisplayed().assertIsFocused()
        compose.runOnIdle {
            val state = repo.state.value
            check(folder.key !in state.lastPhotos)
            check(state.lastPhotos[PhotoRef(id, other.folder).key] == other.path)
            check(state.folderLayouts[folder.key] == FolderLayout(grid = false, rememberPhotoPosition = false))
            check(state.slidePositions[slides] == previous)
            repo.rememberPhoto(previous)
            check(folder.key !in repo.state.value.lastPhotos)
        }
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.onNodeWithText("Family").assertIsDisplayed().performClick()
        first.assertIsDisplayed().assertIsFocused()
        compose.onNodeWithText(appText(R.string.ph_photos)).performClick()
        compose.onNodeWithText(appText(R.string.ph_last)).assertDoesNotExist()
        compose.onNodeWithText(appText(R.string.ph_position)).assertDoesNotExist()
    }

    @Test fun folderCanRememberWhenGlobalSettingIsOffAndReturnToInheriting() {
        val key = PhotoRef(id, "Family").key
        val previous = PhotoRef(id, "Family/image4.jpg")
        browse("Family") { pictures(5) }
        compose.runOnIdle {
            repo.setPhotos(original.copy(rememberPhotoPosition = false))
            repo.folderLayout(key, FolderLayout(grid = true, order = SmbOrder.SIZE))
        }
        compose.onNodeWithText(appText(R.string.folder_controls)).performClick()
        val position = compose.onNodeWithText(appText(R.string.ph_position))
        position.performScrollTo().performClick()
        compose.onNodeWithText(appText(R.string.ph_remember)).performScrollTo().performClick()
        compose.runOnIdle {
            repo.rememberPhoto(previous)
            check(repo.state.value.lastPhoto(key) == previous.path)
        }
        position.performScrollTo().performClick()
        compose.onNodeWithText(appText(R.string.folder_inherited) + " · " + appText(R.string.ph_from_start))
            .performScrollTo().performClick()
        compose.runOnIdle {
            check(repo.state.value.folderLayouts[key] == FolderLayout(grid = true, order = SmbOrder.SIZE))
            check(key !in repo.state.value.lastPhotos)
        }
    }

    @Test fun photoSettingsChangeDefaultWithoutClearingOptedInFolders() {
        val folder = PhotoRef(id, "Family")
        val other = PhotoRef(id, "Other")
        repo.rememberShare(server, "Pictures")
        repo.folderLayout(folder.key, FolderLayout(rememberPhotoPosition = true))
        repo.rememberPhoto(PhotoRef(id, "Family/a.jpg"))
        repo.rememberPhoto(PhotoRef(id, "Other/b.jpg"))
        compose.setContent { net.yukh.twinbox.ui.photos.PhotoSettingsScreen(repo) {} }
        compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(appText(R.string.ph_position)))
        compose.onNodeWithText(appText(R.string.ph_position)).performScrollTo().performClick()
        compose.onNodeWithText(appText(R.string.ph_from_start)).performScrollTo().performClick()
        compose.runOnIdle {
            val state = repo.state.value
            check(!state.photos.rememberPhotoPosition)
            check(state.lastPhoto(folder.key) == "Family/a.jpg")
            check(other.key !in state.lastPhotos)
        }
    }

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    @Test fun gridWaitsForExifThenFocusesEarliestPicture() {
        repo.rememberShare(server, "Pictures")
        val share = repo.state.value.shares.single { it.id == id }
        repo.setPhotos(original.copy(order = PhotoOrder.TAKEN, grid = true, cacheMb = 0, rememberPhotoPosition = false))
        val files = pictures(40).mapIndexed { i, item -> item.copy(mtime = 1700000000000L + i) }
        val early = captureImage(inst.targetContext.cacheDir, "2001:09:24 15:20:00")
        val second = captureImage(inst.targetContext.cacheDir, "2001:09:24 15:20:01")
        val late = captureImage(inst.targetContext.cacheDir, "2002:01:01 12:00:00")
        val gate = java.util.concurrent.CountDownLatch(1)
        val store = PhotoStore(inst.targetContext.cacheDir, stream = {
            if (it.item == files[19]) check(gate.await(10, java.util.concurrent.TimeUnit.SECONDS))
            when (it.item) {
                files[19] -> early
                files[7] -> second
                else -> late
            }.inputStream()
        })
        try {
            compose.setContent {
                val input = LocalInputModeManager.current
                LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
                BrowserScreen(repo, share, emptyList(), emptyMap(), emptySet(), SmbOrder.NAME, "Family", "Family",
                    { opened = it }, { error("Not a video") }, { _, _ -> files }, photoStore = store)
            }
            compose.waitUntil(8000) {
                compose.onAllNodesWithText(appText(R.string.ph_read_dates, 19, 40)).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("image1.jpg").assertDoesNotExist()
        } finally {
            gate.countDown()
        }
        compose.waitUntil(8000) {
            compose.onAllNodes(hasText("image20.jpg") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        val first = compose.onNodeWithText("image20.jpg").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        val next = compose.onNodeWithText("image8.jpg").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        check(first.top == next.top && first.left < next.left) { "$first $next" }
    }

    @Test fun inheritedStartFromTopInFavoriteGrid() = photoReturn(favorite = true, override = null)
    @Test fun inheritedStartFromTopAfterParent() = photoReturn(favorite = false, override = null)
    @Test fun forcedStartFromTopAfterViewer() = photoReturn(favorite = true, override = false)
    @Test fun folderRemembersDespiteGlobalStartFromTop() = photoReturn(favorite = true, override = true)

    @OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
    private fun photoReturn(favorite: Boolean, override: Boolean?) {
        val folder = PhotoRef(id, "Family")
        repo.rememberShare(server, "Pictures")
        val share = repo.state.value.shares.single { it.id == id }
        val files = pictures(80)
        repo.rememberPhoto(PhotoRef(id, files[44].path))
        repo.setPhotos(original.copy(rememberPhotoPosition = override == false, grid = favorite))
        repo.folderLayout(folder.key, FolderLayout(order = SmbOrder.NAME, rememberPhotoPosition = override))
        if (favorite) repo.toggleFavorite(folder.key)
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            val nav = rememberNavController()
            NavHost(nav, startDestination = "home") {
                composable("home") {
                    androidx.compose.material3.Button(onClick = { nav.navigate("files") }) {
                        androidx.compose.material3.Text("Open folder")
                    }
                }
                composable("files") {
                    val root = folder.path.takeIf { favorite }
                    val start = androidx.compose.runtime.remember {
                        if (root == null) "" else repo.state.value.favoriteStartPath(share.id, root)
                    }
                    BrowserScreen(repo, share, emptyList(), emptyMap(), emptySet(), SmbOrder.NAME, start, root,
                        { request ->
                            repo.rememberPhoto(checkNotNull(request.start))
                            nav.navigate("viewer")
                        }, { error("Not a video") },
                        { _, path -> if (path.isEmpty()) listOf(SmbItem("Family", "Family", true)) else files })
                }
                composable("viewer") { androidx.compose.material3.Text("Photo viewer") }
            }
        }
        fun focused(name: String) {
            compose.waitUntil(8000) {
                compose.onAllNodes(hasText(name) and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText(name).assertIsDisplayed()
        }
        fun back() { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK); compose.waitForIdle() }
        val home = compose.onNodeWithText("Open folder")
        home.performClick()
        if (!favorite) compose.onNodeWithText("Family").performClick()
        focused("image1.jpg")
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(44)
        compose.onNodeWithText("image45.jpg").performClick()
        compose.onNodeWithText("Photo viewer").assertIsDisplayed()
        back()
        val expected = if (override == true) "image45.jpg" else "image1.jpg"
        focused(expected)
        back()
        if (favorite) {
            compose.waitUntil(8000) { compose.onAllNodesWithText("Open folder").fetchSemanticsNodes().isNotEmpty() }
            home.performClick()
        } else {
            focused("Family")
            compose.onNodeWithText("Family").performClick()
        }
        focused(expected)
    }

    @Test fun remoteFromMiddleOfPhotoListAndBack() {
        browse("Family", remote = true) { pictures(80) }
        val name = "image45.jpg"
        compose.onNode(hasScrollToIndexAction()).performScrollToIndex(44)
        val row = compose.onNodeWithText(name)
        row.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        row.assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText(appText(R.string.folder_controls)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        compose.onNodeWithText(appText(R.string.ph_photos)).assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_DOWN)
        row.assertIsFocused()
    }

    @Test fun remoteMovesAcrossGridThenUpToViewAtRightEdge() {
        browse("Family", remote = true) { pictures(2) }
        compose.runOnIdle { repo.setPhotos(original.copy(grid = true)) }
        val row = compose.onNodeWithText("image1.jpg")
        row.performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus)
        row.assertIsFocused()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        val last = compose.onNodeWithText("image2.jpg")
        if (last.fetchSemanticsNode().boundsInRoot.left > row.fetchSemanticsNode().boundsInRoot.left) {
            last.assertIsFocused()
            inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_RIGHT)
        }
        compose.onNodeWithText(appText(R.string.folder_controls)).assertIsFocused()
    }

    @Test fun finishedSeriesIsCheckedAfterGoingUpAndCanBeUnmarked() {
        val episode = SmbItem("last.mp4", "Show/last.mp4", false)
        repo.markWatched(id, episode.path)
        browse("Show") { path ->
            if (path == "Show") listOf(episode) else listOf(SmbItem("Show", "Show", true))
        }
        compose.onNodeWithText(episode.name).assertIsDisplayed()
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        compose.waitUntil(5000) { repo.state.value.smbStartPath(id).isEmpty() }
        compose.onNodeWithText("Show").assertIsDisplayed()
        compose.onNodeWithContentDescription(appText(R.string.watched)).assertExists()
        compose.onNodeWithText("Show").performTouchInput { longClick() }
        compose.onNodeWithText(appText(R.string.mark_as_unwatched)).performClick()
        compose.waitUntil(5000) { resumeKey(id, "Show") !in repo.state.value.watched }
        compose.onNodeWithContentDescription(appText(R.string.watched)).assertDoesNotExist()
        check(resumeKey(id, episode.path) !in repo.state.value.watched)
    }

    @Test fun previousHistoryIsRecognizedWithoutOpeningEveryFolder() {
        val episode = SmbItem("last.mkv", "Show/last.mkv", false)
        repo.markWatched(id, episode.path)
        val visited = mutableListOf<String>()
        browse("") { path ->
            visited.add(path)
            if (path == "Show") listOf(episode)
            else listOf(SmbItem("Show", "Show", true), SmbItem("Unknown", "Unknown", true))
        }
        compose.waitUntil(5000) { resumeKey(id, "Show") in repo.state.value.watched }
        compose.onNodeWithContentDescription(appText(R.string.watched)).assertExists()
        compose.runOnIdle { check(visited == listOf("", "Show")) }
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
        browse("Family", remote = true) { listOf(album) }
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
        var attempts = 0
        browse("Family/Old") { path ->
            if (path == "Family") listOf(album) else {
                attempts++
                throw SocketTimeoutException()
            }
        }
        compose.mainClock.advanceTimeBy(2500)
        compose.waitUntil(5000) { compose.onAllNodesWithText(appText(R.string.retry)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText(appText(R.string.retry)).assertIsDisplayed()
        check(attempts == 3)
        check(repo.state.value.smbStartPath(id) == "Family/Old")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
        compose.onNodeWithText(album.name).assertIsDisplayed()
        compose.runOnIdle { check(repo.state.value.smbStartPath(id) == "Family") }
    }
}
