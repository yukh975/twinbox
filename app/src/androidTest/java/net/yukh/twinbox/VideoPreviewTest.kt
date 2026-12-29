package net.yukh.twinbox

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlin.coroutines.EmptyCoroutineContext
import kotlinx.coroutines.Job
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.SmbMediaSource
import net.yukh.twinbox.ui.smb.BrowserScreen
import org.junit.Rule
import org.junit.Test

class VideoPreviewTest {
    @get:Rule val compose = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private val repo get() = (inst.targetContext.applicationContext as TwinboxApp).repo

    // Synthetic AVC test bars. First second is black, then all luma levels are below 45.
    private fun intro() = inst.context.assets.open("intro.mp4").use { it.readBytes() }

    @Test fun darkSceneAfterBlackIntroFromSmbReader() {
        val video = intro()
        val source = SmbMediaSource(video.size.toLong(), EmptyCoroutineContext) { start, data, count ->
            video.copyInto(data, 0, start.toInt(), start.toInt() + count)
            count
        }
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(source)
            val frame = checkNotNull(repo.media.forFrames(retriever, EmptyCoroutineContext))
            check(frame.width in 1..160 && frame.height in 1..90)
            frame.recycle()
        } finally {
            retriever.release()
        }
    }

    @Test fun headerSurvivesRepeatedSeeksAndCancellationStopsReads() {
        val job = Job()
        var fetched = 0
        val source = SmbMediaSource(12L * 1024 * 1024, job) { start, data, count ->
            fetched += count
            data.fill((start / 65536).toByte())
            count
        }
        val out = ByteArray(20)
        repeat(12) {
            check(source.readAt(0, out, 1, 16) == 16 && out[1].toInt() == 0)
            check(source.readAt(65536L * (it + 1), out, 1, 16) == 16 && out[1].toInt() == it + 1)
        }
        check(fetched == 13 * 65536)
        repeat(51) { check(source.readAt(65536L * (it + 13), out, 1, 16) == 16) }
        check(source.readAt(65536L * 64, out, 1, 16) == -1)
        check(fetched == 4 * 1024 * 1024)
        check(source.readAt(0, out, 0, 1) == 1)
        job.cancel()
        check(source.readAt(0, out, 0, 1) == -1)
    }

    @Test fun switchFromListToGridShowsActualFrame() {
        val file = File(inst.targetContext.cacheDir, "intro.mp4")
        file.writeBytes(intro())
        val pick = LocalPick(Uri.fromFile(file).toString(), file.name, file.length())
        val share = Share("preview-test", "Videos", "", kind = ShareKind.GALLERY, picks = listOf(pick))
        val folder = PhotoRef(share.id, "").key
        try {
            repo.folderLayout(folder, FolderLayout(grid = false))
            compose.setContent {
                BrowserScreen(repo, share, emptyList(), emptyMap(), emptySet(), SmbOrder.NAME, "", null,
                    { error("photo") }, { error("video") }, { _, _ -> listOf(SmbItem(file.name, file.name, false, file.length())) })
            }
            compose.onNodeWithText(appText(R.string.folder_controls)).performClick()
            compose.onNodeWithText(appText(R.string.grid_media)).assertIsOff().performClick()
            compose.waitUntil(3000) { repo.state.value.folderLayouts[folder]?.grid == true }
            inst.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
            compose.waitUntil(10000) {
                compose.onAllNodesWithTag("video-frame", useUnmergedTree = true).fetchSemanticsNodes().isNotEmpty()
            }
            val frame = compose.onNodeWithTag("video-frame", useUnmergedTree = true)
                .assertIsDisplayed().fetchSemanticsNode().boundsInRoot
            check(frame.width > 90 * inst.targetContext.resources.displayMetrics.density)
            compose.onNodeWithText(file.name).assertIsDisplayed()
        } finally {
            repo.folderLayout(folder, null)
            file.delete()
        }
    }
}
