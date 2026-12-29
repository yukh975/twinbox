package net.yukh.twinbox.ui.device

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.google.*
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.ui.photos.PhotoTile
import net.yukh.twinbox.ui.player.StartSelectionVideos
import net.yukh.twinbox.ui.player.VideoQueue
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.photos.PhotoRequest
import net.yukh.twinbox.ui.photos.PhotoViewer
import net.yukh.twinbox.ui.photos.StartShow
import net.yukh.twinbox.ui.player.PlayerScreen
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.*

@Composable
internal fun GooglePhotosScreen(repo: AppRepo, proxy: SmbProxy, create: () -> PhotosPicker = { PhotosPicker(now = android.os.SystemClock::elapsedRealtime) }, exit: () -> Unit) {
    var attempt by remember { mutableIntStateOf(0) }
    key(attempt) {
        val picker = remember { create() }
        var qr by remember { mutableStateOf<PairCode?>(null) }
        var waiting by remember { mutableStateOf(false) }
        var items by remember { mutableStateOf<List<PickedFile>?>(null) }
        var error by remember { mutableIntStateOf(0) }
        LaunchedEffect(picker) {
            try {
                val result = withContext(Dispatchers.IO) {
                    picker.select { code ->
                        withContext(Dispatchers.Main) {
                            qr = code
                            waiting = code == null
                        }
                    }
                }
                if (result.isEmpty()) error = R.string.gp_empty
                else {
                    items = result
                    picker.awaitExpiry()
                    error = R.string.gp_expired
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Expired) {
                error = R.string.gp_expired
            } catch (e: PickerError) {
                error = when (e.status) {
                    401,403 -> R.string.gp_denied
                    404,410 -> R.string.gp_expired
                    429 -> R.string.gp_limit
                    else -> R.string.gp_failed
                }
            } catch (_: Exception) {
                error = R.string.gp_failed
            } finally {
                items = null
                qr = null
                withContext(NonCancellable + Dispatchers.IO) { picker.close() }
            }
        }
        val selection = items
        if (selection == null) {
            PairScreen(qr, waiting, error, { attempt++ }, exit)
        } else {
            LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { picker.checkExpiry() }
            Gallery(repo, proxy, picker, selection, exit)
        }
    }
}

@Composable
private fun PairScreen(qr: PairCode?, waiting: Boolean, error: Int, retry: () -> Unit, exit: () -> Unit) {
    val focus = remember { FocusRequester() }
    AutoFocus(focus, error)
    Box(Modifier.fillMaxSize().background(Bg).tvSafeAreaPadding()) {
        ScreenScaffold(appText(R.string.gp_title), showBack = true) {
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
                val side = minOf(maxHeight - 16.dp, maxWidth * .43f, 320.dp)
                Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterHorizontally)) {
                    if (qr != null && error == 0) QrView(qr.link, side.value.toInt().coerceAtLeast(96))
                    else if (error == 0) CircularProgressIndicator(color = Accent)
                    Column(Modifier.widthIn(max = 440.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        when {
                            error != 0 -> Text(appText(error), color = TextMain, fontSize = 19.sp)
                            qr != null -> {
                                Text(appText(R.string.gp_scan), fontSize = 22.sp, color = TextMain)
                                Text(qr.digits, fontSize = 34.sp, letterSpacing = 4.sp, color = Accent)
                                Text(appText(R.string.gp_match), fontSize = 17.sp, color = TextDim)
                            }
                            waiting -> Text(appText(R.string.gp_waiting), color = TextMain, fontSize = 19.sp)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            if (error != 0) PillButton(appText(R.string.retry), retry, focusRequester = focus)
                            PillButton(appText(R.string.cancel), exit, focusRequester = focus.takeIf { error == 0 })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Gallery(repo: AppRepo, proxy: SmbProxy, picker: PhotosPicker, items: List<PickedFile>, exit: () -> Unit) {
    // These objects live only while this route is on the back stack. Never register a persistent share.
    val context = LocalContext.current
    val settings = remember(items) { repo.state.value }
    val selection = remember(items) {
        PickerSelection(items, appText(R.string.gp_title), settings.photos.order, settings.smbOrder)
    }
    val photos = selection.photos
    val grid = settings.photos.grid && photos.isNotEmpty()
    val store = remember(picker) {
        PhotoStore(context.cacheDir, listing = { _, _ -> emptyList() }) { file ->
            picker.photo(items[file.item.path.toInt()], 3840)
        }
    }
    val thumbnails = remember(picker) {
        PhotoStore(context.cacheDir, listing = { _, _ -> emptyList() }) { file ->
            picker.photo(items[file.item.path.toInt()], 320)
        }
    }
    var selected by remember { mutableIntStateOf(0) }
    var viewer by remember { mutableStateOf<PhotoRequest?>(null) }
    var video by remember { mutableStateOf<String?>(null) }
    var queue by remember { mutableStateOf<VideoQueue?>(null) }
    var startVideos by remember { mutableStateOf(false) }
    var startShow by remember { mutableStateOf(false) }
    val list = rememberLazyGridState()
    val activeQueue = queue
    val path = activeQueue?.current ?: video
    val request = viewer
    if (path != null) {
        key(path, activeQueue?.generation) {
            val movie = items[path.toInt()]
            val media = remember {
                NetworkMedia(proxy.urlFor("video.mp4", { picker.videoLength(movie) }) { picker.video(movie, it) },
                    movie.name, "video/mp4")
            }
            DisposableEffect(media) { onDispose { proxy.remove(media.url.substringAfterLast('/')) } }
            PlayerScreen(repo, proxy, null, null, null, onExit = {
                selected = selection.rows.indexOf(path.toInt())
                video = null
                queue = null
            }, onSwitchChannel = {}, onNext = { video = it }, networkMedia = media,
                queue = activeQueue, temporary = selection.progress.getValue(path))
        }
        return
    }
    if (request != null) {
        PhotoViewer(repo, proxy, request, store, temporary = selection.slides,
            clipSource = { file ->
                val movie = items[file.item.path.toInt()]
                proxy.urlFor("video.mp4", { picker.videoLength(movie) }) { picker.video(movie, it) }
            },
            onDisplayed = { selected = selection.rows.indexOf(it.path.toInt()) }) { viewer = null }
        return
    }
    val focus = remember { FocusRequester() }
    val target = remember { selected }
    LaunchedEffect(list) {
        if (list.layoutInfo.visibleItemsInfo.none { it.index == target }) list.scrollToItem(target)
        focus.requestWhenReady()
    }
    Box(Modifier.fillMaxSize().background(Bg).tvSafeAreaPadding()) {
        ScreenScaffold(appText(R.string.gp_title), appText(R.string.gp_temporary), showBack = true, actions = {
            PillButton(appText(R.string.gp_disconnect), exit)
        }) {
            Column(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (photos.isNotEmpty()) PillButton(appText(R.string.ph_show), { startShow = true })
                    if (selection.playable.isNotEmpty()) PillButton(appText(R.string.video_all), { startVideos = true })
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                    LazyVerticalGrid(
                        columns = if (grid) GridCells.Adaptive(148.dp) else GridCells.Fixed(1),
                        modifier = Modifier.weight(1.2f), state = list,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        itemsIndexed(selection.rows, key = { _, id -> id },
                            span = { _, id -> GridItemSpan(if (grid && !items[id].video) 1 else maxLineSpan) }
                        ) { index, id ->
                            val item = items[id]
                            val track = Modifier.onFocusChanged { if (it.hasFocus) selected = index }
                            val requester = focus.takeIf { index == target }
                            if (grid && !item.video) {
                                PhotoTile(thumbnails, photos[index], true, 0, track, requester,
                                    { viewer = PhotoRequest(start = photos[index].ref) }, { startShow = true })
                            } else {
                                val progress = selection.progress[id.toString()]
                                Box(track) {
                                    SettingsRow(item.name, appText(when {
                                        !item.ready -> R.string.gp_processing
                                        !item.video -> R.string.gp_photo
                                        progress?.watched == true -> R.string.watched
                                        (progress?.positionMs ?: 0) > 0 -> R.string.paused
                                        else -> R.string.gp_video
                                    }), focusRequester = requester) {
                                        selected = index
                                        if (progress != null) video = id.toString()
                                        if (!item.video) viewer = PhotoRequest(start = photos[index].ref)
                                    }
                                }
                            }
                        }
                    }
                    val item = items[selection.rows[selected]]
                    Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                        key(item) {
                            val preview by produceState<android.graphics.Bitmap?>(null, item) {
                                delay(180)
                                value = withContext(Dispatchers.IO) {
                                    tryPhoto { picker.photo(item, 640).use { BitmapFactory.decodeStream(it) } }
                                }
                            }
                            preview?.let { Image(it.asImageBitmap(), item.name, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }
    }
    if (startShow) StartShow(repo, null, { startShow = false }) { _, _ ->
        startShow = false
        viewer = PhotoRequest(show = true)
    }
    if (startVideos) StartSelectionVideos(selection.playable, { startVideos = false }) {
        startVideos = false
        queue = it
    }
}
