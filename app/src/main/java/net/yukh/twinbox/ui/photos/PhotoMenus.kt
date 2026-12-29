package net.yukh.twinbox.ui.photos

import android.graphics.Bitmap
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.*

enum class PhotoLaunch {
    STANDARD, FRAME, AUTO_FRAME;

    val isFrame get() = this != STANDARD
    fun shuffled(settings: PhotoSettings) = if (isFrame) settings.frameShuffle else settings.shuffle
    fun withShuffle(settings: PhotoSettings, value: Boolean) =
        if (isFrame) settings.copy(frameShuffle = value) else settings.copy(shuffle = value)
}

data class PhotoRequest(val folder: PhotoRef? = null, val start: PhotoRef? = null,
                        val albumId: String? = null, val show: Boolean = false, val recursive: Boolean = false,
                        val launch: PhotoLaunch = PhotoLaunch.STANDARD)

internal fun AppState.frameRequest(automatic: Boolean = false): PhotoRequest? {
    if (automatic && !photos.autoFrame) return null
    val folder = frameFolder() ?: return null
    val launch = if (automatic) PhotoLaunch.AUTO_FRAME else PhotoLaunch.FRAME
    return PhotoRequest(folder, show = true, recursive = photos.recursive, launch = launch)
}

@Composable
internal fun PhotoDialog(title: String, close: () -> Unit, dismissLabel: Int = R.string.cancel, content: @Composable ColumnScope.(FocusRequester) -> Unit) {
    Dialog(onDismissRequest = close) {
        AmbientDialogKeys()
        val focus = remember(title) { FocusRequester() }
        AutoFocus(focus)
        Column(Modifier.fillMaxWidth().background(Bg, RoundedCornerShape(16.dp))
            .verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, color = TextMain, fontSize = 19.sp)
            content(focus)
            PillButton(appText(dismissLabel), close)
        }
    }
}

@Composable
internal fun PhotoTile(store: PhotoStore, file: PhotoFile, grid: Boolean, cacheMb: Int, modifier: Modifier,
                       focus: FocusRequester?, open: () -> Unit, menu: () -> Unit) {
    val bitmap by produceState<Bitmap?>(null, store, file, cacheMb) {
        value = null
        value = store.thumbnail(file, cacheMb)
    }
    FocusRow(open, modifier, focus, onLongClick = menu, padding = PaddingValues(6.dp)) { focused ->
        val preview = @Composable {
            val size = if (grid) Modifier.fillMaxWidth().aspectRatio(1.45f) else Modifier.size(76.dp, 50.dp)
            val image = bitmap
            if (image != null) Image(image.asImageBitmap(), null, size, contentScale = ContentScale.Crop)
            else Box(size.background(Bg), contentAlignment = Alignment.Center) { Text("▧", color = TextDim) }
        }
        val name = @Composable {
            Text(file.item.name, Modifier.padding(5.dp), color = if (focused) Accent else TextMain,
                maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = if (grid) 14.sp else 16.sp)
        }
        if (grid) Column { preview(); name() } else { preview(); name() }
    }
}

@Composable
internal fun PhotoActions(
    repo: AppRepo, folder: PhotoRef, modifier: Modifier, start: PhotoRef?, entries: List<SmbItem>, open: (PhotoRequest) -> Unit,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val settings = state.photos
    val hasPhotos = remember(entries) { entries.any { it.isPhoto } }
    val hasFolders = remember(entries) { entries.any { it.isDir } }
    var action by remember(folder) { mutableStateOf("") }
    PillButton(appText(R.string.ph_photos), { action = "menu" }, modifier)
    val close = { action = "" }
    when (action) {
        "menu" -> PhotoDialog(appText(R.string.ph_photos), close) { focus ->
            SettingsRow(appText(R.string.ph_show), focusRequester = focus) { action = "start" }
            val last = state.lastPhoto(folder.key)?.takeIf { path -> entries.any { it.isPhoto && it.path == path } }
            if (last != null) SettingsRow(appText(R.string.ph_last), last.substringAfterLast('/')) {
                close()
                open(PhotoRequest(folder, PhotoRef(folder.shareId, last)))
            }
            val favorite = folder.key in state.favorites
            SettingsRow(appText(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites)) {
                repo.toggleFavorite(folder.key)
                close()
            }
            SettingsRow(appText(R.string.ph_frame_folder)) { repo.setPhotos(settings.copy(frame = folder)); close() }
            SettingsRow(appText(R.string.ph_music)) { repo.setPhotos(settings.copy(music = folder)); close() }
            SettingsRow(appText(R.string.ph_albums)) { action = "albums" }
        }
        "start" -> StartShow(repo, settings.recursive || (!hasPhotos && hasFolders), close) { deep, _ ->
            close()
            open(PhotoRequest(folder, start, show = true, recursive = deep))
        }
        "albums" -> Albums(repo, close = close, open = open)
    }
}

@Composable
internal fun SlideOrderRow(shuffle: Boolean, change: (Boolean) -> Unit) {
    SettingsRow(appText(R.string.ph_play_order),
        appText(if (shuffle) R.string.ph_random else R.string.ph_sequential)) { change(!shuffle) }
}

@Composable
internal fun StartShow(
    repo: AppRepo, defaultRecursive: Boolean?, close: () -> Unit,
    launch: PhotoLaunch = PhotoLaunch.STANDARD, canMix: Boolean = true, start: (Boolean, Boolean) -> Unit,
) {
    var deep by remember { mutableStateOf(defaultRecursive == true) }
    var clips by remember { mutableStateOf(repo.state.value.photos.includeClips) }
    var sound by remember { mutableStateOf(repo.state.value.photos.clipSound) }
    var shuffle by remember(launch) { mutableStateOf(launch.shuffled(repo.state.value.photos)) }
    PhotoDialog(appText(R.string.ph_show), close) { focus ->
        SlideOrderRow(shuffle) { shuffle = it }
        if (defaultRecursive != null) SettingsRow(appText(R.string.ph_recursive), checked = deep) { deep = !deep }
        if (canMix) SettingsRow(appText(R.string.slide_video), checked = clips) { clips = !clips }
        if (canMix && clips) SettingsRow(appText(R.string.slide_audio), checked = sound) { sound = !sound }
        PillButton(appText(R.string.play), {
            repo.setPhotos(launch.withShuffle(repo.state.value.photos, shuffle).copy(includeClips = clips, clipSound = sound))
            start(deep, shuffle)
        }, focusRequester = focus)
    }
}

@Composable
internal fun Albums(repo: AppRepo, ref: PhotoRef? = null, close: () -> Unit, open: (PhotoRequest) -> Unit) {
    val state by repo.state.collectAsStateWithLifecycle()
    var creating by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<PhotoAlbum?>(null) }
    val album = remove
    if (album != null) {
        PhotoDialog(appText(R.string.delete) + " · " + album.name, { remove = null }) { focus ->
            PillButton(appText(R.string.delete), { repo.removeAlbum(album.id); remove = null })
            PillButton(appText(R.string.back_164), { remove = null }, focusRequester = focus)
        }
    } else if (creating && ref != null) {
        var name by remember { mutableStateOf("") }
        PhotoDialog(appText(R.string.ph_create), { creating = false }) { focus ->
            TvTextField(name, { name = it.take(80) }, appText(R.string.ph_album_name),
                modifier = Modifier.fillMaxWidth(), keyboardType = androidx.compose.ui.text.input.KeyboardType.Text,
                focusRequester = focus)
            PillButton(appText(R.string.save), {
                if (name.isNotBlank()) { repo.newAlbum(name, ref); close() }
            }, enabled = name.isNotBlank())
        }
    } else PhotoDialog(appText(R.string.ph_albums), close) { focus ->
        if (ref != null) PillButton(appText(R.string.ph_create), { creating = true }, focusRequester = focus)
        if (ref == null && state.photoAlbums.isEmpty()) Text(appText(R.string.ph_album_help), color = TextDim)
        state.photoAlbums.forEachIndexed { i, item ->
            val first = focus.takeIf { ref == null && i == 0 }
            val label = if (item.id == STARRED_PHOTOS) appText(R.string.favorite_group) else item.name
            if (ref != null) {
                SettingsRow(label, checked = ref in item.photos) {
                    if (item.id == STARRED_PHOTOS) repo.starPhoto(ref) else repo.toggleAlbumPhoto(item.id, ref)
                }
            } else {
                SettingsRow(label, item.photos.size.toString(), focusRequester = first) {
                    if (item.photos.isNotEmpty()) { close(); open(PhotoRequest(albumId = item.id)) }
                }
                if (item.id != STARRED_PHOTOS) PillButton(appText(R.string.delete), { remove = item })
            }
        }
    }
}

@Composable
internal fun FolderPicker(repo: AppRepo, state: AppState, close: () -> Unit, save: (PhotoRef?) -> Unit) {
    var current by remember { mutableStateOf<PhotoRef?>(null) }
    val folder = current
    val share = state.shares.firstOrNull { it.id == folder?.shareId }
    var children by remember(folder) { mutableStateOf<List<PhotoRef>?>(null) }
    var error by remember(folder) { mutableStateOf(false) }
    LaunchedEffect(folder) {
        if (share != null && folder != null) {
            val entries = tryPhoto { repo.media.list(share, folder.path) }
            error = entries == null
            children = entries?.filter { it.isDir }?.map { PhotoRef(share.id, it.path) }.orEmpty()
        }
    }
    fun up() {
        if (folder == null) close()
        else current = if (folder.path.isEmpty()) null else folder.copy(path = folder.folder)
    }
    Dialog(onDismissRequest = ::up) {
        AmbientDialogKeys()
        BackHandler { up() }
        key(folder) {
            val focus = remember { FocusRequester() }
            AutoFocus(focus, children)
            Column(Modifier.fillMaxWidth().background(Bg).padding(12.dp)) {
                Text(share?.let { it.displayName + "/" + folder?.path.orEmpty() } ?: appText(R.string.device_and_network),
                    color = TextMain, maxLines = 2, overflow = TextOverflow.Ellipsis)
                PillButton(appText(R.string.back_164), ::up, focusRequester = focus.takeIf { error || (folder != null && children == null) })
                if (folder == null) PillButton(appText(R.string.off), { save(null) }, focusRequester = focus)
                else if (error) Text(appText(R.string.could_not_open_folder), color = Live)
                else if (children != null) PillButton(appText(R.string.ph_choose), { save(folder) }, focusRequester = focus)
                else Text(appText(R.string.opening_folder), color = TextDim)
                LazyColumn {
                    if (folder == null) items(state.shares) { item ->
                        SettingsRow(item.displayName, item.host) { current = PhotoRef(item.id, "") }
                    } else items(children.orEmpty()) { child ->
                        SettingsRow(child.path.substringAfterLast('/')) { current = child }
                    }
                }
            }
        }
    }
}
