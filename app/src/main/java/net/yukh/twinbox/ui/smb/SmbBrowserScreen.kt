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
import net.yukh.twinbox.data.PhotoRef
import net.yukh.twinbox.data.PhotoFile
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
    sortOrder: net.yukh.twinbox.data.SmbOrder,
    startPath: String,
    favoriteRoot: String?,
    onPhotos: (PhotoRequest) -> Unit,
    onPlay: (String) -> Unit,
    listing: suspend (Share, String) -> List<SmbItem> = repo.media::list,
    onPlayAll: (VideoQueue) -> Unit = {},
) {
    val root = favoriteRoot.orEmpty()
    var path by rememberSaveable { mutableStateOf(startPath.takeIf { it.isInFolder(root) } ?: root) }
    val atRoot = path == root
    var focusPath by rememberSaveable { mutableStateOf("") }
    var reload by remember { mutableStateOf(0) }
    var items by remember(path, reload) { mutableStateOf(emptyList<SmbItem>()) }
    var loading by remember(path, reload) { mutableStateOf(true) }
    var error by remember(path, reload) { mutableStateOf("") }
    val state by repo.state.collectAsStateWithLifecycle()
    val folderRef = PhotoRef(share.id, path)
    val grid = state.photos.grid && items.any { it.isPhoto }
    var videoFolder by remember { mutableStateOf<String?>(null) }
    var slideFolder by remember { mutableStateOf<PhotoRef?>(null) }
    var albumPhoto by remember { mutableStateOf<PhotoRef?>(null) }
    val listState = rememberSaveable(path, saver = LazyGridState.Saver) { LazyGridState() }
    val targetPath = focusPath.ifBlank { state.lastPhotos[folderRef.key].orEmpty() }
    val itemFocus = remember { FocusRequester() }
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
                    items = items - item
                    focusPath = items.getOrNull(at.coerceAtMost(items.lastIndex))?.path.orEmpty()
                    repo.forgetPath(share.id, item.path)
                    closeDelete()
                }
                .onFailure { deleteError = friendlySmbError(it) }
            deleting = false
        }
    }

    val resumed = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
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
        suspend fun focusList() {
            when {
                error.isNotBlank() || (items.isEmpty() && folder != root) -> retryFocus.requestWhenReady()
                items.isNotEmpty() -> {
                    val index = items.indexOfFirst { it.path == targetPath }.coerceAtLeast(0)
                    if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
                    itemFocus.requestWhenReady()
                }
            }
        }
        error = ""
        // Never mount old thumbnails or navigation targets before verifying this directory.
        loading = true
        items = emptyList()
        try {
            val fresh = listing(share, folder)
            if (folder != path) return@LaunchedEffect
            items = fresh.orderedBy(sortOrder)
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
            error = if (share.local) appText(R.string.device_error) else friendlySmbError(failure)
        }
        if (menuItem !in items) menuItem = null
        if (confirm !in items) confirm = null
        loading = false
        withFrameNanos { }
        if (menuItem == null && confirm == null) focusList()
    }
    BackHandler(enabled = !atRoot) { up() }
    BackHandler(enabled = menuItem != null) { closeMenu() }
    BackHandler(enabled = confirm != null) { closeDelete() }

    videoFolder?.let { folder ->
        StartVideos(share, folder, sortOrder, listing, { videoFolder = null; closeMenu() }) { queue ->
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
    val pad = screenContentPad()
    val tv = isTvDevice()
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderBackButton()
                Text(share.displayName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
                if (!loading && error.isEmpty()) PhotoActions(repo, folderRef,
                    selected?.takeIf { it.isPhoto && it in items }?.let { PhotoRef(share.id, it.path) }, items, onPhotos)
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
                    if (share.kind != ShareKind.TREE) PillButton(
                        if (share.local) appText(R.string.device_remove)
                        else if (contextItem.isDir) appText(R.string.delete_folder_177) else appText(R.string.delete_file_178),
                        { if (!menuBusy) askDelete(contextItem) },
                        focusRequester = if (canMark || contextItem.isPhoto) null else menuFocus,
                    )
                    PillButton(appText(R.string.cancel), ::closeMenu,
                        focusRequester = if (share.kind == ShareKind.TREE && !canMark && !contextItem.isPhoto) menuFocus else null)
                    if (menuError.isNotBlank()) Text(menuError, fontSize = 15.sp, color = Live)
                }
                loading -> EmptyState(appText(R.string.opening_folder))
                error.isNotBlank() -> EmptyState(
                    appText(R.string.could_not_open_folder),
                    error,
                    actionText = appText(R.string.retry),
                    onAction = { reload++ },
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
                        span = { _, entry -> GridItemSpan(if (grid && entry.isPhoto) 1 else maxLineSpan) }) { index, it ->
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
                                starModifier = Modifier.onFocusChanged { f -> if (f.isFocused) selected = null },
                            )
                        } else if (it.isPhoto) {
                            PhotoTile(repo.photoStore, PhotoFile(share, it), grid, state.photos.cacheMb,
                                Modifier.onFocusChanged { f -> if (f.isFocused) selected = it },
                                itemFocus.takeIf { index == focusIndex }, { activate(it) }, { showMenu(it) })
                        } else FocusLine(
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
                            subtitle = when {
                                stoppedAt != null -> appText(R.string.stopped_at_1_s_2_s, stoppedAt.clock(), humanSize(it.size))
                                else -> humanSize(it.size)
                            },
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
        Icon(icon, status, tint = if (focused) Accent else TextDim, modifier = Modifier.size(26.dp))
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
        if (tv && subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, color = TextDim)
    }
}
