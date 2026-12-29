package net.yukh.twinbox.ui.device

import net.yukh.twinbox.data.*
import net.yukh.twinbox.google.PickedFile
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.player.TemporaryVideo

/** Keys are indices into one immutable selection. Nothing here belongs in AppState. */
internal class PickerSelection(
    items: List<PickedFile>, title: String, photoOrder: PhotoOrder, videoOrder: SmbOrder,
) {
    private val source = Share("picker", title, "", kind = ShareKind.GALLERY)
    private val byName = compareBy<Int> { items[it].name.lowercase() }.thenBy { it }
    // Picker only reports creation time. Never fetch the originals to sort a selection.
    private val byDate = compareBy<Int> { items[it].created.takeUnless { time -> time == 0L } ?: Long.MAX_VALUE }
    private val photoIds = items.indices.filterNot { items[it].video }
        .sortedWith(if (photoOrder == PhotoOrder.NAME) byName else byDate.then(byName))
    private val videoName = compareBy<Int> { SmbClient.naturalKey(items[it].name) }
    private val videoIds = items.indices.filter { items[it].video }.sortedWith(
        if (videoOrder == SmbOrder.DATE) compareByDescending<Int> { items[it].created }.then(videoName)
        else videoName
    )
    val rows = photoIds + videoIds
    val photos = photoIds.map { id ->
        val item = items[id]
        PhotoFile(source, SmbItem(item.name, id.toString(), false, mtime = item.created),
            PhotoMetadata(item.width, item.height, item.taken, item.camera))
    }
    val playable = videoIds.filter { items[it].ready }.map { it.toString() }
    val slides by lazy { (photos + playable.map { path ->
        val movie = items[path.toInt()]
        val clip = SmbItem(movie.name, path, false, mtime = movie.created)
        PhotoFile(source, if (clip.isVideo) clip else clip.copy(name = movie.name + ".mp4"))
    }).sortedWith { left, right ->
        val order = if (photoOrder == PhotoOrder.NAME) byName else byDate.then(byName)
        order.compare(left.item.path.toInt(), right.item.path.toInt())
    } }
    val progress = playable.mapIndexed { index, path ->
        path to TemporaryVideo(playable.getOrNull(index - 1), playable.getOrNull(index + 1))
    }.toMap()
}
