package net.yukh.twinbox.ui.player

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.orderedBy
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.photos.SlideDeck
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim

/** Only the active player owns this queue. Paths are relative to a single source. */
internal class VideoQueue(val shareId: String, paths: List<String>, random: Boolean, loop: Boolean) {
    init { require(paths.isNotEmpty()) }

    private var deck by mutableStateOf(SlideDeck(paths, null, random, loop))
    var shuffle by mutableStateOf(random)
        private set
    var repeatAll by mutableStateOf(loop)
        private set
    var generation by mutableIntStateOf(0)
        private set
    val current get() = checkNotNull(deck.current)
    fun peek(direction: Int) = deck.next(direction)

    fun change(shuffled: Boolean, looping: Boolean) {
        deck = deck.reordered(shuffled, repeatAll = looping)
        shuffle = shuffled
        repeatAll = looping
    }

    fun skipBroken(from: Int): Boolean {
        if (from != generation) return true
        deck.reject(current)
        return advance(from, 1)
    }

    fun advance(from: Int, direction: Int): Boolean {
        // Ignore late end callbacks from the previous decoder after a manual skip.
        if (from != generation) return true
        if (deck.next(direction, commit = true) == null) return false
        generation++
        return true
    }
}

/** List metadata only, iteratively. A folder can have videos only in its descendants. */
internal suspend fun folderVideos(
    share: Share, root: String, deep: Boolean, order: SmbOrder,
    listing: suspend (Share, String) -> List<SmbItem>,
): List<String> = withContext(Dispatchers.Default) {
    val pending = ArrayDeque(listOf(root))
    val seen = hashSetOf<String>()
    val result = mutableListOf<String>()
    while (pending.isNotEmpty()) {
        ensureActive()
        val folder = pending.removeLast()
        if (!seen.add(folder)) continue
        val entries = listing(share, folder).orderedBy(order)
        for (item in entries) if (item.isVideo) result += item.path
        if (deep) for (item in entries.asReversed()) if (item.isDir) pending.addLast(item.path)
    }
    result
}

@Composable
private fun VideoOptions(shuffle: Boolean, loop: Boolean, focus: FocusRequester? = null, change: (Boolean, Boolean) -> Unit) {
    SettingsRow(appText(R.string.video_order),
        appText(if (shuffle) R.string.ph_random else R.string.ph_sequential), focusRequester = focus) { change(!shuffle, loop) }
    SettingsRow(appText(R.string.ph_repeat), checked = loop) { change(shuffle, !loop) }
}

@Composable
internal fun QueueDialog(queue: VideoQueue, close: () -> Unit) {
    PhotoDialog(appText(R.string.video_queue), close, R.string.close) { focus ->
        VideoOptions(queue.shuffle, queue.repeatAll, focus, queue::change)
    }
}

@Composable
internal fun StartSelectionVideos(paths: List<String>, close: () -> Unit, start: (VideoQueue) -> Unit) {
    var shuffle by remember { mutableStateOf(false) }
    var loop by remember { mutableStateOf(false) }
    PhotoDialog(appText(R.string.video_all), close) { focus ->
        VideoOptions(shuffle, loop) { random, repeat -> shuffle = random; loop = repeat }
        PillButton(appText(R.string.play), { start(VideoQueue("picker", paths, shuffle, loop)) },
            focusRequester = focus)
    }
}

@Composable
internal fun StartVideos(
    share: Share, folder: String, order: SmbOrder,
    listing: suspend (Share, String) -> List<SmbItem>,
    close: () -> Unit, start: (VideoQueue) -> Unit,
) {
    var deep by remember { mutableStateOf(false) }
    var shuffle by remember { mutableStateOf(false) }
    var loop by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableIntStateOf(0) }
    if (loading) LaunchedEffect(folder) {
        val queue = try {
            val paths = folderVideos(share, folder, deep, order, listing)
            withContext(Dispatchers.Default) {
                if (paths.isEmpty()) null else VideoQueue(share.id, paths, shuffle, loop)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            message = R.string.could_not_open_folder
            loading = false
            return@LaunchedEffect
        }
        if (queue == null) {
            message = R.string.video_none
            loading = false
        } else start(queue)
    }
    PhotoDialog(appText(R.string.video_all), close) { focus ->
        if (loading) {
            Text(appText(R.string.opening_folder), color = TextDim)
        } else {
            SettingsRow(appText(R.string.ph_recursive), checked = deep) { deep = !deep; message = 0 }
            VideoOptions(shuffle, loop) { random, repeat -> shuffle = random; loop = repeat }
            if (message != 0) Text(appText(message), color = Live)
        }
        PillButton(appText(R.string.play), { if (!loading) loading = true }, focusRequester = focus, enabled = !loading)
    }
}
