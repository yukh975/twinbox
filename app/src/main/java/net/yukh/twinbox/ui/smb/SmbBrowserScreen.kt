package net.yukh.twinbox.ui.smb

import net.yukh.twinbox.ui.player.StartVideos
import net.yukh.twinbox.ui.player.VideoQueue

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.grid.*
import net.yukh.twinbox.ui.photos.*
import net.yukh.twinbox.data.FolderLayout
import net.yukh.twinbox.data.lastPhoto
import net.yukh.twinbox.data.remembersPhotoPosition
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.data.folderOrder
import net.yukh.twinbox.data.PhotoRef
import net.yukh.twinbox.data.PhotoFile
import net.yukh.twinbox.data.PhotoStore
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PauseCircleFilled
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.flow.collectLatest
import net.yukh.twinbox.data.foldersWithHistory
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import net.yukh.twinbox.smb.isMissingDirectory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.isInFolder
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.favoriteKey
import net.yukh.twinbox.data.resumeKey
import net.yukh.twinbox.data.ShareKind
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.smb.orderedBy
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.SmbMediaInfo
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.EmptyState
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.OK_HOLD
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.player.clock
import net.yukh.twinbox.ui.player.qualityClass
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

@Composable
internal fun SmbBrowserScreen(
    repo: AppRepo,
    shareId: String,
    startPath: String,
    favoriteRoot: String?,
    onPhotos: (PhotoRequest) -> Unit,
    onPlay: (path: String) -> Unit,
    onPlayAll: (VideoQueue) -> Unit,
    onBack: () -> Unit,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val share = state.shares.firstOrNull { it.id == shareId }
    if (share == null) {
        val backFocus = remember { FocusRequester() }
        AutoFocus(backFocus)
        Column(Modifier.fillMaxSize().background(Bg)) {
            Box(Modifier.weight(1f)) {
                EmptyState(appText(R.string.share_not_found), actionText = appText(R.string.back_164), onAction = onBack, focusRequester = backFocus)
            }
            if (isTvDevice()) HintBar()
        }
        return
    }
    BrowserScreen(repo, share, state.favorites, state.resume, state.watched, state.smbOrder, startPath, favoriteRoot, onPhotos, onPlay, onPlayAll = onPlayAll)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BrowserScreen(
    repo: AppRepo,
    share: Share,
    favorites: List<String>,
    resume: Map<String, Long>,
    watched: Set<String>,
    sortOrder: SmbOrder,
    startPath: String,
    favoriteRoot: String?,
    onPhotos: (PhotoRequest) -> Unit,
    onPlay: (String) -> Unit,
    listing: suspend (Share, String) -> List<SmbItem> = repo.media::list,
    onPlayAll: (VideoQueue) -> Unit = {},
    photoStore: PhotoStore = repo.photoStore,
) {
    val root = favoriteRoot.orEmpty()
    var path by rememberSaveable { mutableStateOf(startPath.takeIf { it.isInFolder(root) } ?: root) }
    val atRoot = path == root
    var focusPath by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    // The cache lives only while this folder is open. Reload also drops stale frames.
    val videoFrames = remember(share, path, reload) { android.util.LruCache<SmbItem, android.graphics.Bitmap>(16) }
    var allItems by remember(path, reload) { mutableStateOf(emptyList<SmbItem>()) }
    var loading by remember(path, reload) { mutableStateOf(true) }
    var error by remember(path, reload) { mutableStateOf("") }
    val state by repo.state.collectAsStateWithLifecycle()
    val folderRef = PhotoRef(share.id, path)
    val layout = state.folderLayouts[folderRef.key] ?: FolderLayout()
    val photoCount = remember(allItems) { allItems.count { it.isPhoto } }
    val hasPhotos = photoCount > 0
    val gridEnabled = layout.grid ?: (state.photos.grid && (hasPhotos || share.local || share.extraProtocol))
    val order = layout.order ?: if (hasPhotos) state.photos.order.folderOrder() else sortOrder
    var filter by rememberSaveable(path) { mutableStateOf(0) }
    var searching by remember(path) { mutableStateOf(false) }
    var measuring by remember(path) { mutableStateOf(false) }
    var searchFocus by remember { mutableStateOf(false) }
    var viewMenu by remember(path) { mutableStateOf(false) }
    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    // Never give the grid a provisional mtime order. Lazy grids keep the first visible
    // item's key across reorders, which can move the viewport halfway down an album.
    var captures by remember(share, allItems, order) { mutableStateOf<Map<String, Long>?>(null) }
    var scanned by remember(share, allItems, order) { mutableStateOf(0) }
    val sorting = order == SmbOrder.TAKEN && hasPhotos && captures == null && (filter == 0 || filter == 2)
    LaunchedEffect(share, allItems, order, resumed, sorting) {
        if (resumed && sorting) {
            scanned = 0
            captures = photoStore.captureTimes(share, allItems) { scanned = it }
        }
    }
    val visibleItems = remember(allItems, order, captures, filter, watched) {
        if (sorting) return@remember emptyList<SmbItem>()
        allItems.filter { item ->
            item.isDir || when (filter) {
                1 -> item.isVideo
                2 -> item.isPhoto
                3 -> item.isVideo && resumeKey(share.id, item.path) !in watched
                else -> !item.isSubtitle
            }
        }.orderedBy(order, captures.orEmpty())
    }
    val items by androidx.compose.runtime.rememberUpdatedState(visibleItems)
    val grid = gridEnabled && items.any { it.isPhoto || it.isVideo }
    var videoFolder by remember { mutableStateOf<String?>(null) }
    var slideFolder by remember { mutableStateOf<PhotoRef?>(null) }
    var albumPhoto by remember { mutableStateOf<PhotoRef?>(null) }
    val listState = rememberSaveable(path, saver = LazyGridState.Saver) { LazyGridState() }
    val targetPath = if (filter == 0) focusPath.ifBlank { state.lastPhoto(folderRef.key).orEmpty() } else focusPath
    val itemFocus = remember { FocusRequester() }
    val viewFocus = remember { FocusRequester() }
    val retryFocus = remember { FocusRequester() }
    val focusIndex = items.indexOfFirst { it.path == targetPath }.coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    var selected by remember(path, reload) { mutableStateOf<SmbItem?>(null) }
    var menuItem by remember { mutableStateOf<SmbItem?>(null) }
    var menuBusy by remember { mutableStateOf(false) }
    var menuError by remember { mutableStateOf("") }
    val menuFocus = remember { FocusRequester() }
    var confirm by remember { mutableStateOf<SmbItem?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var deleteError by remember { mutableStateOf("") }
    val cancelFocus = remember { FocusRequester() }
    val holdMillis = LocalViewConfiguration.current.longPressTimeoutMillis
    var pressed by remember(path, reload) { mutableStateOf<SmbItem?>(null) }
    var consumeRelease by remember(path, reload) { mutableStateOf(false) }

    fun focusFirstEntry() {
        focusPath = ""
        selected = null
        scope.launch {
            withFrameNanos { }
            if (items.isEmpty()) retryFocus.requestWhenReady() else {
                listState.scrollToItem(0)
                itemFocus.requestWhenReady()
            }
        }
    }

    fun focusView(entry: SmbItem) {
        selected = entry
        focusPath = entry.path
        viewFocus.requestFocus()
    }

    // Both header actions return to the selected entry, even after a layout change.
    val returnToFile = Modifier.onPreviewKeyEvent { event ->
        val file = selected
        if (sorting || event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown ||
            file == null || file !in items) return@onPreviewKeyEvent false
        focusPath = file.path
        scope.launch {
            withFrameNanos { }
            val index = items.indexOf(file)
            if (index < 0) return@launch
            if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
            itemFocus.requestWhenReady()
        }
        true
    }

    fun rememberLocation(folder: String) {
        repo.rememberPosition(null, share.id, folder, favoriteRoot?.takeIf { folder.isInFolder(it) })
    }

    fun open(to: String, focusAfter: String) {
        focusPath = focusAfter
        path = to
    }

    fun up() {
        // Back can be pressed again before the parent listing finishes, especially on SMB.
        val from = path
        if (from == root) return
        val parent = from.substringBeforeLast('/', "")
        rememberLocation(parent)
        open(parent, from)
    }

    fun activate(item: SmbItem) {
        when {
            item.isDir -> open(item.path, "")
            item.isPhoto -> {
                // The folder policy, not a second saved focus path, determines the return point.
                focusPath = ""
                rememberLocation(path)
                onPhotos(PhotoRequest(folderRef, PhotoRef(share.id, item.path)))
            }
            item.isPlayable -> {
                focusPath = item.path
                rememberLocation(path)
                onPlay(item.path)
            }
        }
    }

    val focusedFile = (menuItem ?: selected)?.takeIf { it.isPlayable && it in items }
    val metadata = remember(share, path) { mutableStateMapOf<SmbItem, SmbMediaInfo?>() }
    val focusedInfo = metadata[focusedFile]
    val metadataReady = focusedFile in metadata
    LaunchedEffect(share, path, items, loading) {
        if (loading) return@LaunchedEffect
        val files = items.filter { it.isPlayable && it.path.substringBeforeLast('/', "") == path }
        val cached = repo.smbMediaCache.cached(share, files)
        metadata.putAll(cached)
        val pending = files.filterNot { it in metadata }.toMutableSet()
        while (pending.isNotEmpty()) {
            // Смена фокуса меняет приоритет следующего файла, не прерывая текущий.
            val file = selected?.takeIf { it in pending } ?: pending.first()
            pending.remove(file)
            val info = runCatching { repo.media.mediaInfo(share, file) }.getOrElse {
                if (it is CancellationException) throw it
                null
            }?.takeIf { it.durationMs != null || it.width != null && it.height != null }
            metadata[file] = info
            if (info != null) repo.smbMediaCache.save(share, file, info)
        }
    }

    fun showMenu(item: SmbItem) {
        focusPath = item.path
        menuError = ""
        menuItem = item
        scope.launch { menuFocus.requestWhenReady() }
    }

    fun closeMenu() {
        if (menuBusy) return
        menuItem = null
        scope.launch { withFrameNanos { }; itemFocus.requestWhenReady() }
    }

    fun changeWatched(item: SmbItem, seen: Boolean) {
        if (menuBusy) return
        menuBusy = true
        menuError = ""
        scope.launch {
            runCatching {
                val paths = if (seen && item.isDir) SmbClient.watchableTree(share, item, repo.media::list) else setOf(item.path)
                repo.setSmbWatched(share.id, item.path, paths, seen)
                repo.refreshFolderWatch(share, path, allItems)
            }.onSuccess {
                menuBusy = false
                closeMenu()
            }.onFailure {
                if (it is CancellationException) throw it
                menuError = friendlySmbError(it)
                menuBusy = false
            }
        }
    }

    fun askDelete(item: SmbItem) {
        deleteError = ""
        focusPath = item.path
        confirm = item
        menuItem = null
        scope.launch { cancelFocus.requestWhenReady() }
    }

    fun closeDelete() {
        confirm = null
        scope.launch { withFrameNanos { }; if (items.isNotEmpty()) itemFocus.requestWhenReady() }
    }

    fun delete(item: SmbItem) {
        if (deleting) return
        deleting = true
        deleteError = ""
        scope.launch {
            runCatching {
                if (share.local) repo.unlinkPick(share, item.path) else SmbClient.delete(share, item)
            }
                .onSuccess {
                    val at = items.indexOf(item)
                    allItems = allItems - item
                    focusPath = items.getOrNull(at.coerceAtMost(items.lastIndex))?.path.orEmpty()
                    repo.forgetPath(share.id, item.path)
                    repo.refreshFolderWatch(share, path, allItems)
                    closeDelete()
                }
                .onFailure { deleteError = friendlySmbError(it) }
            deleting = false
        }
    }

    // Some remotes send only down and up. Handle those as well as native key repeats.
    LaunchedEffect(pressed, selected, resumed) {
        val item = pressed ?: return@LaunchedEffect
        if (!resumed || item != selected) {
            pressed = null
            return@LaunchedEffect
        }
        kotlinx.coroutines.delay(holdMillis)
        if (pressed == item && menuItem == null && item in items) {
            pressed = null
            consumeRelease = true
            showMenu(item)
        }
    }
    LaunchedEffect(path, reload, resumed) {
        if (!resumed) {
            consumeRelease = false
            return@LaunchedEffect
        }
        val folder = path
        error = ""
        // Never mount old thumbnails or navigation targets before verifying this directory.
        loading = true
        allItems = emptyList()
        try {
            val fresh = net.yukh.twinbox.smb.readFolder(!share.local) { listing(share, folder) }
            if (folder != path) return@LaunchedEffect
            repo.refreshFolderWatch(share, folder, fresh)
            // A header action or a restored back stack can still hold a photo path.
            // Keep explicit return targets for subfolders and videos.
            if (!searchFocus && !repo.state.value.remembersPhotoPosition(folderRef.key) &&
                fresh.any { it.isPhoto && it.path == focusPath }) focusPath = ""
            searchFocus = false
            allItems = fresh
            rememberLocation(folder)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            if (folder != path) return@LaunchedEffect
            if (folder != root && failure.isMissingDirectory()) {
                menuItem = null
                confirm = null
                open(folder.substringBeforeLast('/', ""), "")
                return@LaunchedEffect
            }
            repo.errors.record(net.yukh.twinbox.data.Problem.FOLDER)
            error = if (share.local) appText(R.string.device_error) else friendlySmbError(failure)
        }
        if (menuItem !in allItems) menuItem = null
        if (confirm !in allItems) confirm = null
        loading = false
    }
    LaunchedEffect(path, reload, resumed, loading, sorting) {
        if (!resumed || loading || sorting || menuItem != null || confirm != null) return@LaunchedEffect
        withFrameNanos { }
        when {
            error.isNotBlank() || (items.isEmpty() && (path != root || filter != 0)) -> retryFocus.requestWhenReady()
            items.isNotEmpty() -> {
                // A restored scroll offset can leave the first tile only partly visible.
                if (focusIndex == 0 || listState.layoutInfo.visibleItemsInfo.none { it.index == focusIndex }) {
                    listState.scrollToItem(focusIndex)
                }
                if (!viewMenu) itemFocus.requestWhenReady()
            }
        }
    }
    // Older installations only marked episodes. Check visible folders one at a time
    // after scrolling settles. Use known listings first and do not fetch video metadata.
    LaunchedEffect(share, path, resumed, loading, items) {
        if (share.local || !resumed || loading || items.none { it.isDir }) return@LaunchedEffect
        val candidates = repo.state.value.foldersWithHistory(share.id, path)
        val pending = items.filter { it.isDir && it.path in candidates }.mapTo(mutableSetOf()) { it.path }
        if (pending.isEmpty()) return@LaunchedEffect
        snapshotFlow { listState.layoutInfo.visibleItemsInfo.map { it.key } }.collectLatest { visible ->
            if (pending.isEmpty()) return@collectLatest
            kotlinx.coroutines.delay(200)
            for (key in visible) {
                if (key !is String || key !in pending) continue
                val children = try {
                    repo.media.cached(share, key) ?: listing(share, key)
                } catch (error: Exception) {
                    if (error is CancellationException) throw error
                    // A failed listing says nothing about watched status.
                    pending.remove(key)
                    continue
                }
                repo.refreshFolderWatch(share, key, children)
                pending.remove(key)
            }
        }
    }
    BackHandler(enabled = !atRoot) { up() }
    BackHandler(enabled = menuItem != null) { closeMenu() }
    BackHandler(enabled = confirm != null) { closeDelete() }

    videoFolder?.let { folder ->
        StartVideos(share, folder, order, listing, { videoFolder = null; closeMenu() }) { queue ->
            videoFolder = null
            menuItem = null
            onPlayAll(queue)
        }
    }
    slideFolder?.let { folder ->
        StartShow(repo, true, { slideFolder = null; closeMenu() }) { deep, _ ->
            slideFolder = null
            menuItem = null
            onPhotos(PhotoRequest(folder, show = true, recursive = deep))
        }
    }
    albumPhoto?.let { ref ->
        Albums(repo, ref, { albumPhoto = null }, onPhotos)
    }
    if (measuring && resumed) ShareSpeed(repo, share, allItems) { measuring = false }
    if (searching && resumed) SearchDialog(path, { listing(share, it) }, { searching = false }) { hit ->
        searching = false
        filter = 0
        searchFocus = true
        open(if (hit.isDir) hit.path else hit.path.substringBeforeLast('/', ""), if (hit.isDir) "" else hit.path)
        reload++
    }
    if (viewMenu) FolderOptions(layout, gridEnabled, order, filter, allItems.any { it.isVideo }, hasPhotos,
        defaultPosition = state.photos.rememberPhotoPosition,
        search = { searching = true },
        measure = if (share.local || share.extraProtocol || allItems.none { !it.isDir && it.size > 0 }) null
            else ({ measuring = true }),
        change = { next ->
            repo.folderLayout(folderRef.key, next)
            if (next?.order != layout.order && hasPhotos && !repo.state.value.remembersPhotoPosition(folderRef.key)) {
                focusPath = ""
                selected = null
            }
            if (next != null && next.rememberPhotoPosition != layout.rememberPhotoPosition &&
                !repo.state.value.remembersPhotoPosition(folderRef.key)) {
                viewMenu = false
                focusFirstEntry()
            }
        },
        select = {
            filter = it
            focusFirstEntry()
        },
        mark = { repo.markFolderVideos(share, path, allItems, it) },
        close = { viewMenu = false })
    val pad = screenContentPad()
    val tv = isTvDevice()
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderBackButton()
                Text(share.displayName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
                if (!loading && error.isEmpty()) {
                    PillButton(appText(R.string.folder_controls), { viewMenu = true }, returnToFile, viewFocus)
                    Spacer(Modifier.width(if (tv) 16.dp else 12.dp))
                    PhotoActions(repo, folderRef, returnToFile,
                        selected?.takeIf { it.isPhoto && it in items }?.let { PhotoRef(share.id, it.path) },
                        items, onPhotos)
                }
            }
            Text(
                share.location + if (path.isBlank()) "" else "/$path",
                modifier = if (tv) Modifier else Modifier.heightIn(max = 96.dp).verticalScroll(rememberScrollState()),
                fontSize = 13.sp, color = TextDim, maxLines = if (tv) 2 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (focusedFile != null && confirm == null) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val fileKey = resumeKey(share.id, focusedFile.path)
                WatchStatusIcon(watched = fileKey in watched, paused = fileKey in resume)
                val duration = focusedInfo?.durationMs?.clock()?.let { appText(R.string.duration_1_s, it) }
                val width = focusedInfo?.width
                val height = focusedInfo?.height
                val quality = if (width != null && height != null) "${qualityClass(width, height)} · ${width}×$height" else null
                val details = listOfNotNull(duration, quality).joinToString(" · ")
                Text(details.ifBlank { if (metadataReady) appText(R.string.file_details_unavailable) else appText(R.string.reading_file_details) },
                    fontSize = 14.sp, color = TextDim)
            }
        }

        val target = confirm
        val contextItem = menuItem
        // Иначе отпущенный после долгого нажатия OK срабатывает на «Отмена» в только что открытом меню.
        Box(
            Modifier.weight(1f).onPreviewKeyEvent { e ->
                val isOk = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (!consumeRelease || !isOk) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyUp) consumeRelease = false
                true
            },
        ) {
            when {
                target != null -> Column(
                    Modifier.fillMaxSize()
                        .then(if (tv) Modifier else Modifier.verticalScroll(rememberScrollState()))
                        .padding(horizontal = pad, vertical = 24.dp),
                ) {
                    Text(
                        if (share.local) target.name else appText(if (target.isDir) R.string.delete_folder else R.string.delete_file, target.name),
                        fontSize = 24.sp, color = TextMain,
                    )
                    Text(
                        if (share.local) appText(R.string.device_keep_original)
                        else if (target.isDir) appText(R.string.this_permanently_deletes_the_folder_and)
                        else appText(R.string.this_permanently_deletes_the_file_from),
                        fontSize = 15.sp, color = TextDim, modifier = Modifier.padding(top = 8.dp),
                    )
                    if (deleteError.isNotBlank()) {
                        Text(appText(R.string.could_not_delete_1_s, deleteError), fontSize = 15.sp, color = Live, modifier = Modifier.padding(top = 12.dp))
                    }
                    Spacer(Modifier.height(24.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        PillButton(if (deleting) appText(R.string.deleting) else appText(if (share.local) R.string.device_remove else R.string.delete), { delete(target) })
                        PillButton(appText(R.string.cancel), ::closeDelete, focusRequester = cancelFocus)
                    }
                }
                contextItem != null -> Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = pad, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(contextItem.name, fontSize = 24.sp, color = TextMain, maxLines = if (tv) 2 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
                    val canMark = contextItem.isDir || contextItem.isPlayable
                    val seen = resumeKey(share.id, contextItem.path) in watched
                    if (contextItem.isDir) {
                        PillButton(appText(R.string.ph_show), {
                            if (!menuBusy) slideFolder = PhotoRef(share.id, contextItem.path)
                        }, focusRequester = menuFocus)
                        PillButton(appText(R.string.video_all), {
                            if (!menuBusy) videoFolder = contextItem.path
                        })
                    }
                    if (contextItem.isPhoto) {
                        PillButton(appText(R.string.ph_albums), {
                            albumPhoto = PhotoRef(share.id, contextItem.path)
                            closeMenu()
                        }, focusRequester = menuFocus)
                    }
                    if (canMark) {
                        val label = when {
                            menuBusy -> appText(R.string.processing_folder)
                            seen -> appText(R.string.mark_as_unwatched)
                            else -> appText(R.string.mark_as_watched)
                        }
                        PillButton(label, { changeWatched(contextItem, !seen) }, focusRequester = menuFocus.takeUnless { contextItem.isDir })
                    }
                    if (!share.extraProtocol && share.kind != ShareKind.TREE) PillButton(
                        if (share.local) appText(R.string.device_remove)
                        else if (contextItem.isDir) appText(R.string.delete_folder_177) else appText(R.string.delete_file_178),
                        { if (!menuBusy) askDelete(contextItem) },
                        focusRequester = if (canMark || contextItem.isPhoto) null else menuFocus,
                    )
                    PillButton(appText(R.string.cancel), ::closeMenu,
                        focusRequester = if ((share.extraProtocol || share.kind == ShareKind.TREE) && !canMark && !contextItem.isPhoto) menuFocus else null)
                    if (menuError.isNotBlank()) Text(menuError, fontSize = 15.sp, color = Live)
                }
                loading -> EmptyState(appText(R.string.opening_folder))
                sorting -> EmptyState(appText(R.string.ph_read_dates, scanned, photoCount))
                error.isNotBlank() -> EmptyState(
                    appText(R.string.could_not_open_folder),
                    error,
                    actionText = appText(R.string.retry),
                    onAction = { reload++ },
                    focusRequester = retryFocus,
                )
                items.isEmpty() && filter != 0 -> EmptyState(
                    appText(R.string.no_files_match),
                    actionText = appText(R.string.show_everything),
                    onAction = { filter = 0 },
                    focusRequester = retryFocus,
                )
                items.isEmpty() && !atRoot -> EmptyState(
                    appText(R.string.folder_is_empty),
                    actionText = appText(R.string.up),
                    onAction = ::up,
                    focusRequester = retryFocus,
                )
                items.isEmpty() -> EmptyState(appText(R.string.folder_is_empty))
                else -> LazyVerticalGrid(
                    columns = if (grid) GridCells.Adaptive(148.dp) else GridCells.Fixed(1),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = pad)
                        .onPreviewKeyEvent { e ->
                            val item = selected?.takeIf { it in items } ?: return@onPreviewKeyEvent false
                            if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                                val event = e.nativeKeyEvent
                                when {
                                    e.type == KeyEventType.KeyDown && pressed == null -> pressed = item
                                    e.type == KeyEventType.KeyDown && event.repeatCount > 0 -> {
                                        pressed = null
                                        consumeRelease = true
                                        showMenu(item)
                                    }
                                    e.type == KeyEventType.KeyUp && pressed != null -> {
                                        val same = pressed == item
                                        pressed = null
                                        if (same && !event.isCanceled) {
                                            if (event.eventTime - event.downTime >= holdMillis) showMenu(item)
                                            else activate(item)
                                        }
                                    }
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            val at = items.indexOf(item)
                            if (e.key == Key.DirectionRight && !item.isDir) {
                                // Keep horizontal navigation inside a grid row and the star on folders.
                                val visible = listState.layoutInfo.visibleItemsInfo
                                val row = visible.firstOrNull { it.index == at }?.row
                                if (!grid || visible.none { it.row == row && it.index > at }) {
                                    focusView(item)
                                    return@onPreviewKeyEvent true
                                }
                            }
                            val wrapTo = when {
                                items.size < 2 -> null
                                e.key == Key.DirectionDown && at == items.lastIndex -> items.first()
                                e.key == Key.DirectionUp && at == 0 -> null
                                else -> null
                            }
                            if (wrapTo != null) {
                                focusPath = wrapTo.path
                                scope.launch {
                                    listState.scrollToItem(items.indexOf(wrapTo))
                                    repeat(2) { withFrameNanos { } }
                                    itemFocus.requestWhenReady()
                                }
                                return@onPreviewKeyEvent true
                            }
                            if (e.key == Key.Menu) {
                                showMenu(item)
                                true
                            } else {
                                false
                            }
                        },
                    state = listState,
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(items, key = { _, it -> it.path },
                        span = { _, entry -> GridItemSpan(if (grid && (entry.isPhoto || entry.isVideo)) 1 else maxLineSpan) }) { index, it ->
                        val key = resumeKey(share.id, it.path)
                        val stoppedAt = if (it.isPlayable) resume[key] else null
                        val seen = key in watched
                        if (it.isDir) {
                            val favKey = favoriteKey(share.id, it.path)
                            ShareRow(
                                name = it.name,
                                favorite = favKey in favorites,
                                onOpen = { activate(it) },
                                onOpenMenu = { showMenu(it) },
                                watched = seen,
                                onToggleFavorite = { repo.toggleFavorite(favKey) },
                                focusRequester = if (index == focusIndex) itemFocus else null,
                                openModifier = Modifier.onFocusChanged { f -> if (f.isFocused) selected = it },
                                starModifier = Modifier
                                    .onFocusChanged { f -> if (f.isFocused) selected = null }
                                    .onPreviewKeyEvent { event ->
                                        if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionRight)
                                            return@onPreviewKeyEvent false
                                        focusView(it)
                                        true
                                    },
                            )
                        } else if (it.isPhoto) {
                            PhotoTile(photoStore, PhotoFile(share, it), grid, state.photos.cacheMb,
                                Modifier.onFocusChanged { f -> if (f.isFocused) selected = it },
                                itemFocus.takeIf { index == focusIndex }, { activate(it) }, { showMenu(it) })
                        } else FocusLine(
                            tile = grid && it.isVideo,
                            preview = if (it.isVideo) ({ VideoTile(repo, share, it, grid, videoFrames) }) else null,
                            duration = metadata[it]?.durationMs?.takeIf { ms -> ms > 0 }?.clock(),
                            progress = if (it.isVideo && stoppedAt != null && !seen)
                                metadata[it]?.durationMs?.takeIf { ms -> ms > 0 }?.let { ms ->
                                    (stoppedAt.toFloat() / ms).coerceIn(0f, 1f)
                                } else null,
                            icon = when {
                                stoppedAt != null -> Icons.Filled.PauseCircleFilled
                                seen -> Icons.Filled.CheckCircle
                                it.isVideo -> Icons.Filled.Movie
                                it.isAudio -> Icons.Filled.MusicNote
                                else -> Icons.AutoMirrored.Filled.InsertDriveFile
                            },
                            status = when {
                                stoppedAt != null -> appText(R.string.playback_position_saved)
                                seen -> appText(R.string.watched)
                                else -> null
                            },
                            title = it.name,
                            subtitle = (when {
                                stoppedAt != null -> appText(R.string.stopped_at_1_s_2_s, stoppedAt.clock(), humanSize(it.size))
                                else -> humanSize(it.size)
                            }) + state.viewedAt[key]?.let { date ->
                                " · " + appText(R.string.viewed_last, java.text.DateFormat.getDateInstance(
                                    java.text.DateFormat.SHORT).format(java.util.Date(date)))
                            }.orEmpty(),
                            dim = !it.isPlayable,
                            focusRequester = if (index == focusIndex) itemFocus else null,
                            onFocused = { selected = it },
                            onClick = { activate(it) },
                            onLongClick = { showMenu(it) },
                        )
                    }
                }
            }
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.open), OK_HOLD to appText(R.string.menu), "BACK" to if (atRoot) appText(R.string.back) else appText(R.string.up)))
    }
}

private fun humanSize(bytes: Long): String {
    if (bytes <= 0) return ""
    val units = listOf(appText(R.string.b), appText(R.string.kb), appText(R.string.mb), appText(R.string.gb), appText(R.string.tb))
    var v = bytes.toDouble()
    var i = 0
    while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
    return if (i <= 1) "${v.toInt()} ${units[i]}" else String.format(java.util.Locale.US, "%.1f %s", v, units[i])
}

@Composable
internal fun WatchStatusIcon(watched: Boolean, paused: Boolean = false) {
    val (icon, description) = when {
        paused -> Icons.Filled.PauseCircleFilled to appText(R.string.playback_paused)
        watched -> Icons.Filled.CheckCircle to appText(R.string.watched)
        else -> Icons.Outlined.RadioButtonUnchecked to appText(R.string.unwatched)
    }
    Icon(
        icon,
        contentDescription = description,
        tint = if (watched || paused) Accent else TextDim,
        modifier = Modifier.size(20.dp),
    )
}

@Composable
private fun FocusLine(
    tile: Boolean,
    preview: (@Composable () -> Unit)?,
    duration: String?,
    progress: Float?,
    icon: ImageVector,
    status: String?,
    title: String,
    subtitle: String,
    dim: Boolean,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val tv = isTvDevice()
    FocusRow(
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = Modifier.onFocusChanged { if (it.isFocused) onFocused() },
        focusRequester = focusRequester,
        padding = PaddingValues(horizontal = 16.dp, vertical = 11.dp),
    ) { focused ->
        if (tile) {
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(Bg), contentAlignment = Alignment.Center) {
                    Icon(Icons.Filled.Movie, null, Modifier.size(32.dp), tint = TextDim)
                    preview?.invoke()
                    if (status != null) Icon(icon, status, Modifier.align(Alignment.TopEnd).size(24.dp).background(Bg), tint = Accent)
                }
                Text(title, fontSize = 14.sp, color = if (focused) Accent else TextMain)
                if (duration != null) Text(duration, fontSize = 13.sp, color = TextMain)
                Text(subtitle, fontSize = 12.sp, color = TextDim)
                if (progress != null) androidx.compose.material3.LinearProgressIndicator(
                    progress = { progress }, modifier = Modifier.fillMaxWidth(), color = Accent)
            }
            return@FocusRow
        }
        preview?.invoke()
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(icon, status, tint = if (focused) Accent else TextDim, modifier = Modifier.size(26.dp))
            if (progress != null) androidx.compose.material3.LinearProgressIndicator(
                progress = { progress }, modifier = Modifier.width(32.dp).padding(top = 3.dp), color = Accent,
            )
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 18.sp,
                color = when {
                    focused -> Accent
                    dim -> TextDim
                    else -> TextMain
                },
                maxLines = if (tv) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
            if (!tv && subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = TextDim)
        }
        if (duration != null) Text(duration, Modifier.padding(horizontal = 6.dp), fontSize = 14.sp, color = TextMain)
        if (tv && subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = TextDim)
    }
}
