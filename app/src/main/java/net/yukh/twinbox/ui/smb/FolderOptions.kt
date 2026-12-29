package net.yukh.twinbox.ui.smb

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.settings.*

@Composable
internal fun FolderOptions(layout: FolderLayout, grid: Boolean, order: SmbOrder, filter: Int,
    videos: Boolean, photos: Boolean, defaultPosition: Boolean, search: () -> Unit, measure: (() -> Unit)?, change: (FolderLayout?) -> Unit,
    select: (Int) -> Unit, mark: (Boolean) -> Unit, close: () -> Unit) {
    val labels = listOf(R.string.show_everything, R.string.videos_filter, R.string.photos_filter, R.string.unseen_filter)
    PhotoDialog(appText(R.string.folder_controls), close) { first ->
        fun source(custom: Boolean) = appText(if (custom) R.string.folder_custom else R.string.folder_inherited)
        SettingsRow(appText(R.string.grid_media), subtitle = source(layout.grid != null),
            checked = grid, focusRequester = first) { change(layout.copy(grid = !grid)) }
        if (photos || layout.rememberPhotoPosition != null) {
            fun positionLabel(save: Boolean) = appText(if (save) R.string.ph_remember else R.string.ph_from_start)
            OptionRow(appText(R.string.ph_position), layout.rememberPhotoPosition, listOf(null, true, false),
                { if (it == null) source(false) + " · " + positionLabel(defaultPosition) else positionLabel(it) },
                { change(layout.copy(rememberPhotoPosition = it)) }, detail = "")
        }
        val sorts = listOfNotNull(SmbOrder.NAME, SmbOrder.TAKEN.takeIf { photos || order == it },
            SmbOrder.DATE, SmbOrder.DATE_ASC, SmbOrder.SIZE)
        OptionRow(appText(R.string.smb_sort), order, sorts, ::sortLabel,
            { change(layout.copy(order = it)) }, detail = source(layout.order != null))
        OptionRow(appText(R.string.folder_filter), filter, labels.indices.toList(), { appText(labels[it]) },
            { select(it); close() }, detail = "")
        SettingsRow(appText(R.string.find_nested)) { close(); search() }
        if (measure != null) SettingsRow(appText(R.string.smb_speed)) { close(); measure() }
        SettingsRow(appText(R.string.folder_reset)) { change(null); select(0); close() }
        if (videos) {
            var armed by remember { mutableStateOf<Boolean?>(null) }
            for (seen in listOf(true, false)) {
                SettingsRow(appText(if (seen) R.string.video_seen_all else R.string.video_unseen_all),
                    trailing = if (armed == seen) appText(R.string.confirm_all_videos) else "") {
                    if (armed == seen) { mark(seen); close() } else armed = seen
                }
            }
        }
    }
}

private val decoder = Semaphore(1)

@Composable
internal fun VideoTile(
    repo: AppRepo, share: Share, file: SmbItem, grid: Boolean,
    cache: android.util.LruCache<SmbItem, Bitmap>,
) {
    key(cache, file) {
        val bitmap by produceState(cache.get(file)) {
            if (value != null) return@produceState
            delay(350)
            decoder.withPermit {
                value = withContext(Dispatchers.IO) {
                    try { repo.media.frame(share, file) }
                    catch (cancel: CancellationException) { throw cancel }
                    catch (_: Exception) { null }
                }?.also { cache.put(file, it) }
            }
        }
        bitmap?.let {
            val area = if (grid) Modifier.fillMaxSize() else Modifier.padding(end = 8.dp).size(76.dp, 44.dp)
            Image(it.asImageBitmap(), null, area.testTag("video-frame"), contentScale = ContentScale.Crop)
        }
    }
}
