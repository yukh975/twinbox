package net.yukh.twinbox.data

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.content.Context
import coil.imageLoader
import android.net.ConnectivityManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.yukh.twinbox.iptv.Epg
import net.yukh.twinbox.iptv.EpgCache
import net.yukh.twinbox.iptv.M3u
import net.yukh.twinbox.iptv.PlaylistLink
import net.yukh.twinbox.iptv.PlaylistLoader
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.iptv.isAdult
import net.yukh.twinbox.iptv.visibleChannels
import net.yukh.twinbox.iptv.visibilityKey
import net.yukh.twinbox.smb.SmbMediaCache
import net.yukh.twinbox.smb.SmbItem
import java.io.File
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Единая точка данных приложения: плейлисты → каналы, EPG, шары SMB.
 * В памяти держим разобранные каналы и программу передач, на диск — настройки и кэш.
 */
class AppRepo(private val context: Context, appScope: CoroutineScope) {
    private val undo = RemovalWindow(appScope)
    internal val pendingUndo get() = undo.pending

    @Synchronized
    internal fun undoRemoval(action: RemovedItem) {
        if (undo.consume(action)) update(action.restore)
    }

    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    val media = MediaFiles(context)
    internal val errors = ErrorLog(context)
    val photoStore = PhotoStore(context.cacheDir, media::list) { media.stream(it.share, it.item.path, 0) }
    private val prefs = PrefsStore(context)
    internal val restorePoint = RestorePoint(context)
    private val _state = MutableStateFlow(prefs.load())
    val state: StateFlow<AppState> = _state.asStateFlow()

    internal val parental = ParentalPin(java.io.File(context.noBackupFilesDir, "iptv-parental"))
    private val _channels = MutableStateFlow<List<TvChannel>>(emptyList())
    internal val sourceChannels = _channels.asStateFlow()
    val channels: StateFlow<List<TvChannel>> = combine(
        _channels,
        _state.map { Triple(it.hideAdultCategories, it.hiddenChannels, it.hiddenGroups) }.distinctUntilChanged(),
        parental.mode,
    ) { all, (adult, ids, groups), pin ->
        val visible = all.visibleChannels(adult || pin == PinMode.LOCKED)
        if (ids.isEmpty() && groups.isEmpty()) visible
        else visible.filterNot { it.group in groups || (ids.isNotEmpty() && it.visibilityKey in ids) }
    }.stateIn(appScope, SharingStarted.Eagerly, emptyList())

    private val _epg = MutableStateFlow(Epg.EMPTY)
    val epg: StateFlow<Epg> = combine(_epg, state.map { it.guideOffsetMinutes }.distinctUntilChanged()) { raw, minutes ->
        raw.shifted(minutes)
    }.stateIn(appScope, SharingStarted.Eagerly, Epg.EMPTY)

    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()
    private val syncLock = Mutex()

    private val epgLock = Mutex()
    private val guideCache = EpgCache(context.cacheDir)
    private var activeGuideKey: String? = null

    private fun guideKey(urls: List<String>) =
        guideCache.key(urls, _state.value.playlists.map { it.id })

    private suspend fun restoreGuide() = withContext(Dispatchers.IO) {
        epgLock.withLock {
            val key = guideKey(guideUrls())
            if (key != activeGuideKey) {
                _epg.value = guideCache.read(key) ?: Epg.EMPTY
                activeGuideKey = key
            }
        }
    }

    init {
        // Удаляем выгрузки и остатки оборванных загрузок предыдущих версий.
        for (name in listOf("epg.xml", "epg.xml.part", "epg.xml.part.tmp")) {
            File(context.filesDir, name).delete()
        }
    }

    val playlistLoader = PlaylistLoader(context)
    internal val previews = ResumePreviewCache(context.cacheDir, appScope, state.value.resumeCard)
    private var fileSession = 0L
    val smbMediaCache = SmbMediaCache(context.cacheDir)

    init {
        appScope.launch(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val cutoff = now - CACHE_LIFETIME_MS
            photoStore.trim(state.value.photos.cacheMb, now)
            epgLock.withLock { guideCache.expire(cutoff) }
            smbMediaCache.expire(cutoff)
        }
    }

    /** Сразу, в том же кадре, что и OK: строка в настройках не должна молчать. */
    fun notePlaylistSync() {
        _sync.value = SyncState(running = true, text = appText(R.string.refreshing_playlists), failed = false)
    }

    @Synchronized
    private fun update(transform: (AppState) -> AppState) {
        val current = _state.value
        val changed = transform(current)
        val card = changed.resumeCard
        val next = if (card != null && (card.key !in changed.resume ||
                changed.shares.none { it.id == card.key.substringBefore('|') })) {
            changed.copy(resumeCard = null)
        } else changed
        if (next == current) return
        if (next.shares != current.shares) undo.clear()
        if (next.resumeCard != current.resumeCard) previews.select(next.resumeCard)
        _state.value = next
        prefs.save(next)
    }

    /** Сначала записываем проверенную копию. При ошибке оставляем действующие настройки и кэши. */
    suspend fun restoreSettings(snapshot: SettingsSnapshot) = withContext(Dispatchers.IO) {
        syncLock.withLock {
            synchronized(this@AppRepo) {
                val local = _state.value.shares.filter { it.local }
                val restored = snapshot.state.copy(shares = snapshot.state.shares.filterNot { source ->
                    source.local || local.any { it.id == source.id }
                } + local)
                restorePoint.write(_state.value, restored)
                check(prefs.save(restored)) { appText(R.string.could_not_save_settings) }
                fileSession++
                undo.clear()
                photoStore.clear()
                playlistLoader.clearForRestore()
                net.yukh.twinbox.smb.SmbClient.clearForRestore()
                activeGuideKey = null
                skipTarget = ""
                skipChain = 0
                _channels.value = emptyList()
                _epg.value = Epg.EMPTY
                _sync.value = SyncState()
                previews.select(restored.resumeCard)
                _state.value = restored
            }
        }
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun storageUsage() = withContext(Dispatchers.IO) {
        context.filesDir.usableSpace to mapOf(
            StorageItem.GUIDE to guideCache.bytes,
            StorageItem.LOGOS to (context.imageLoader.diskCache?.size ?: 0L),
            StorageItem.SMB to smbMediaCache.bytes,
            StorageItem.THUMBNAILS to photoStore.bytes,
            StorageItem.PREVIEW to previews.bytes(),
            StorageItem.CHANNEL_HISTORY to state.value.recentChannels.size.toLong(),
            StorageItem.FILE_HISTORY to (state.value.resume.keys + state.value.watched + state.value.viewedAt.keys).size.toLong(),
        )
    }

    @OptIn(coil.annotation.ExperimentalCoilApi::class)
    suspend fun clearStorage(item: StorageItem) = withContext(Dispatchers.IO) {
        when (item) {
            StorageItem.GUIDE -> epgLock.withLock {
                guideCache.clear()
                _epg.value = Epg.EMPTY
                activeGuideKey = null
            }
            StorageItem.LOGOS -> {
                context.imageLoader.diskCache?.clear()
                context.imageLoader.memoryCache?.clear()
            }
            StorageItem.SMB -> smbMediaCache.clear()
            StorageItem.THUMBNAILS -> photoStore.clear()
            StorageItem.PREVIEW -> previews.clear()
            else -> synchronized(this@AppRepo) {
                val previous = state.value
                val next = previous.clearHistory(item)
                check(prefs.save(next))
                if (previous != next) undo.offer(previous.undoHistory(item))
                if (item == StorageItem.FILE_HISTORY) previews.select(null)
                _state.value = next
            }
        }
    }

    private fun scheduleRefresh() {
        playlistLoader.scheduleReload(state.value.nextRefreshDelay(_epg.value.loadedAt.takeIf {
            _epg.value.channels.isNotEmpty()
        } ?: 0L, System.currentTimeMillis()))
    }

    fun setPhotos(settings: PhotoSettings) = update { state ->
        val next = state.copy(photos = settings)
        if (state.photos.rememberPhotoPosition == settings.rememberPhotoPosition) next
        else next.copy(lastPhotos = state.lastPhotos.filterKeys(next::remembersPhotoPosition))
    }

    fun rememberPhoto(ref: PhotoRef, slideshow: String? = null) = update {
        it.withPhotoPosition(ref, slideshow)
    }

    fun starPhoto(ref: PhotoRef) = update { state ->
        val next = state.toggleStar(ref)
        if (state.favoritePhoto(ref)) undo.offer(undoList(state.photoAlbums, next.photoAlbums,
            { it.photoAlbums }, { copy(photoAlbums = it) }))
        next
    }

    fun newAlbum(name: String, ref: PhotoRef) = update {
        val album = PhotoAlbum(java.util.UUID.randomUUID().toString(), name.trim(), listOf(ref))
        it.copy(photoAlbums = it.photoAlbums + album)
    }

    fun toggleAlbumPhoto(id: String, ref: PhotoRef) = update { st ->
        st.copy(photoAlbums = st.photoAlbums.map {
            if (it.id != id) it else it.copy(photos = if (ref in it.photos) it.photos - ref else it.photos + ref)
        })
    }

    fun removeAlbum(id: String) = update { it.copy(photoAlbums = it.photoAlbums.filterNot { album -> album.id == id }) }

    @Synchronized
    fun resetGroup(group: SettingsGroup): Boolean {
        val now = _state.value
        val next = now.defaultsFor(group)
        if (now == next || !prefs.save(next)) return false
        _state.value = next
        if (group == SettingsGroup.IPTV || group == SettingsGroup.IPTV_OPTIONS) scheduleRefresh()
        return true
    }

    fun setPlaylistHours(hours: Int) {
        update { it.copy(playlistHours = hours) }
        scheduleRefresh()
    }

    fun setGuideHours(hours: Int) {
        update { it.copy(guideHours = hours) }
        scheduleRefresh()
    }

    fun setGuideOffset(minutes: Int) = update { it.copy(guideOffsetMinutes = minutes) }
    fun setReconnectAttempts(count: Int) = update { it.copy(reconnectAttempts = count) }

    fun setAutoUpdate(on: Boolean) = update { it.copy(autoUpdate = on) }

    fun setVideoViewMode(mode: VideoViewMode) = update { it.copy(videoViewMode = mode) }

    fun setAutoPlayLast(enabled: Boolean) = update { it.copy(autoPlayLast = enabled) }
    fun setStreamInfo(enabled: Boolean) = update { it.copy(showStreamInfo = enabled) }
    fun setPreferredAudio(code: String) = update { it.copy(preferredAudio = code, seriesAudio = null) }
    fun setAudioDelay(ms: Int) = update { it.copy(audioDelayMs = ms.coerceIn(-1000, 1000)) }
    fun rememberSeriesAudio(track: SeriesAudio) = update { it.copy(seriesAudio = track) }
    fun setSmbOrder(order: SmbOrder) = update { it.copy(smbOrder = order) }
    fun cardSize(percent: Int) = update { it.copy(cardSize = percent.coerceIn(80, 125)) }
    fun captions(show: Boolean) = update { it.copy(cardCaptions = show) }
    fun interfaceScale(percent: Int) = update { it.copy(interfaceScale = percent.coerceIn(85, 130)) }
    fun speed(percent: Int) = update { it.copy(speedPercent = percent.coerceIn(50, 200)) }
    fun subtitleDelay(ms: Int) = update { it.copy(subtitleDelayMs = ms.coerceIn(-5000, 5000)) }
    fun seekStep(sec: Int) = update { it.copy(seekStep = sec.coerceIn(5, 60)) }
    fun bigStep(min: Int) = update { it.copy(bigSeekMinutes = min.coerceIn(1, 15)) }
    fun folderLayout(key: String, layout: FolderLayout?) = update { st ->
        val other = st.folderLayouts - key
        val next = st.copy(folderLayouts = if (layout == null || layout == FolderLayout()) other else
            (other.toList().takeLast(199).toMap() + (key to layout)))
        if (next.remembersPhotoPosition(key)) next else next.copy(lastPhotos = next.lastPhotos - key)
    }

    fun markFolderVideos(share: Share, path: String, items: List<SmbItem>, seen: Boolean) {
        val videos = items.filter { it.isVideo }.mapTo(hashSetOf()) { resumeKey(share.id, it.path) }
        if (videos.isEmpty()) return
        update { st ->
            val next = st.copy(watched = if (seen) st.watched + videos else st.watched - videos, resume = st.resume - videos)
            next.withFolderWatch(share.id, path, items) { media.cached(share, it) }
        }
    }
    internal fun toggleVisibility(key: String, category: Boolean) = update { st ->
        val original = if (category) st.hiddenGroups else st.hiddenChannels
        val next = if (key in original) original - key else original + key
        if (category) st.copy(hiddenGroups = next) else st.copy(hiddenChannels = next)
    }

    fun continueCount(count: Int) = update { it.copy(continueCount = count.coerceIn(1, 10)) }

    fun setNavigationSounds(enabled: Boolean) = update { it.copy(navigationSounds = enabled) }
    fun showClock(show: Boolean) = update { it.copy(showClock = show) }
    fun moveShelf(section: HomeSection, delta: Int) = update { it.moveShelf(section, delta) }
    fun moveCard(id: String, delta: Int) = update { it.copy(homeOrder = it.homeOrder.moveCard(id, delta)) }
    fun reduceMotion(value: Boolean) = update { it.copy(reduceMotion = value) }

    fun toggleSection(section: HomeSection) = update {
        val hidden = it.hiddenSections
        it.copy(hiddenSections = if (section in hidden) hidden - section else hidden + section,
            startSection = it.startSection?.takeUnless { start -> start == section })
    }

    // Only the running session owns the timer, never a backup or a new process.
    var sleepDeadlineMs = 0L

    fun setStartSection(value: HomeSection?) = update { it.copy(startSection = value) }
    fun setConfirmExit(value: Boolean) = update { it.copy(confirmExit = value) }
    fun setOsdSeconds(value: Int) = update { it.copy(osdSeconds = value) }
    fun setSubtitlePercent(value: Int) = update { it.copy(subtitlePercent = value) }
    fun setSubtitleColor(value: SubtitleColor) = update { it.copy(subtitleColor = value) }
    fun setFileBehavior(value: FileBehavior) = update { it.copy(fileBehavior = value) }
    fun setWatchedThreshold(seconds: Int) {
        require(seconds in WATCHED_BEFORE_END)
        update { it.copy(watchedBeforeEndSec = seconds) }
    }
    fun setAutoNext(on: Boolean) = update { it.copy(autoNext = on) }

    fun setBufferSec(sec: Int) = update { it.copy(bufferSec = sec, iptvBufferSec = it.iptvBufferSeconds()) }

    fun setIptvBufferSec(sec: Int) = update { it.copy(iptvBufferSec = sec) }

    fun setHideAdultCategories(hide: Boolean) = update { it.copy(hideAdultCategories = hide) }

    fun moveFavorite(name: String, delta: Int) = update { st ->
        val ordered = st.favoriteChannels.distinct().toMutableList()
        val index = ordered.indexOf(name)
        if (index < 0 || index + delta !in ordered.indices) st
        else {
            ordered.add(index + delta, ordered.removeAt(index))
            st.copy(favoriteChannels = ordered)
        }
    }

    fun toggleFavoriteChannel(name: String) = update { st ->
        val old = st.favoriteChannels
        val next = if (name in old) old - name else old + name
        if (name in old) undo.offer(undoList(old, next, { it.favoriteChannels }, { copy(favoriteChannels = it) }))
        st.copy(favoriteChannels = next)
    }

    fun addRecentChannel(channel: TvChannel) = update { st ->
        if (channel.isAdult()) return@update st
        st.copy(lastChannelKey = channel.id, recentChannels = (listOf(channel.name) + (st.recentChannels - channel.name)).take(20))
    }

    fun setChannelGroup(group: String) = update { it.copy(playbackChannelGroup = group) }

    fun rememberTvCategory(group: String) = update { it.copy(channelGroup = group) }

    var zapDirection = 1
    var skipTarget = ""
    var skipChain = 0

    fun addPlaylist(name: String, url: String) {
        val id = System.currentTimeMillis().toString(36)
        update {
            it.copy(playlists = it.playlists + Playlist(id = id, name = name.ifBlank { url }, url = url.trim()))
        }
    }

    /** Одноразовый импорт файла, который можно положить в каталог приложения через ADB. */
    @Synchronized
    fun importPlaylistFile() {
        val dir = context.getExternalFilesDir(null) ?: return
        val file = File(dir, "iptv-url.txt")
        if (!file.isFile) return
        val url = runCatching {
            require(file.length() in 1..8192)
            val text = file.readText(Charsets.UTF_8).trim().removePrefix("\uFEFF").trim()
            val uri = URI(text)
            require(uri.host != null && (uri.scheme.equals("https", true) || uri.scheme.equals("http", true)))
            text
        }.getOrElse {
            Log.w(TAG, "Не удалось прочитать URL из iptv-url.txt")
            return
        }
        val current = _state.value
        val next = if (current.playlists.any { it.url == url }) current else {
            val id = System.currentTimeMillis().toString(36)
            current.copy(playlists = current.playlists + Playlist(id, PlaylistLink.defaultName(url), url))
        }
        if (!prefs.save(next)) return
        _state.value = next
        if (file.delete()) {
            Log.i(TAG, "Плейлист из iptv-url.txt сохранён, файл удалён")
        } else {
            Log.w(TAG, "Не удалось удалить iptv-url.txt после импорта")
        }
    }

    fun removePlaylist(id: String) = update { st -> st.copy(playlists = st.playlists.filterNot { it.id == id }) }

    fun setEpgUrl(url: String) = update { it.copy(epgUrl = url.trim()) }

    // --- SMB: серверы и шары (Kodi-путь: сервер → список шар → папки) ---

    fun addServer(host: String, domain: String, user: String, password: String, name: String = ""): Server {
        val clean = host.trim().removePrefix("smb://").trim('/')
        val id = "srv-" + System.currentTimeMillis().toString(36)
        val server = Server(
            id = id, host = clean, name = name.ifBlank { clean }, domain = domain.trim(),
            user = user.trim(), password = password, lastUsed = System.currentTimeMillis(),
        )
        update { it.copy(servers = it.servers + server) }
        return server
    }

    /** Шары хранят копию логина сервера и адрес в id — переносим их вслед за сервером. */
    fun updateServer(server: Server) = update { st ->
        val old = st.servers.firstOrNull { it.id == server.id } ?: return@update st
        val moved = mutableMapOf<String, String>()
        val shares = st.shares.map { s ->
            if (!s.isOn(old)) return@map s
            s.copy(
                id = shareId(server.host, s.share.ifBlank { s.name }),
                host = server.host, domain = server.domain, user = server.user, password = server.password,
            ).also { moved[s.id] = it.id }
        }.distinctBy { it.id }
        fun renamed(id: String) = moved[id] ?: id
        fun renamedFolder(key: String) = key.substringBefore('|').let { renamed(it) + key.removePrefix(it) }
        st.mapPhotoRefs { it.copy(shareId = renamed(it.shareId)) }.copy(
            servers = st.servers.map { if (it.id == server.id) server else it },
            shares = shares,
            seriesAudio = st.seriesAudio?.let { it.copy(directory = renamedFolder(it.directory)) },
            favorites = st.favorites.map(::renamedFolder).distinct(),
            favoriteFolderPaths = st.favoriteFolderPaths.mapKeys { (key, _) -> renamedFolder(key) },
            lastShareId = st.lastShareId?.let(::renamed),
            smbFolderPaths = st.smbFolderPaths.mapKeys { (id, _) -> renamed(id) },
            viewedAt = st.viewedAt.mapKeys { renamedFolder(it.key) },
            dismissedVideos = st.dismissedVideos.mapTo(mutableSetOf(), ::renamedFolder),
            folderLayouts = st.folderLayouts.mapKeys { renamedFolder(it.key) },
            resumeCard = st.resumeCard?.let { it.copy(key = renamedFolder(it.key)) },
            resume = st.resume.mapKeys { (key, _) -> renamed(key.substringBefore('|')) + "|" + key.substringAfter('|') },
            watched = st.watched.map { key -> renamed(key.substringBefore('|')) + "|" + key.substringAfter('|') }.toSet(),
        )
    }

    /** ошибка подключения видна на экране сервера, а не только в логе */
    fun setServerError(serverId: String, error: String) = update { st ->
        st.copy(servers = st.servers.map { if (it.id == serverId) it.copy(error = error) else it })
    }

    fun touchServer(serverId: String) = update { st ->
        st.copy(servers = st.servers.map { if (it.id == serverId) it.copy(lastUsed = System.currentTimeMillis(), error = "") else it })
    }

    fun removeServer(id: String) = update { st ->
        val server = st.servers.firstOrNull { it.id == id } ?: return@update st
        val rest = st.servers - server
        val gone = st.shares.filter { s -> s.isOn(server) && rest.none { s.isOn(it) } }.map { it.id }.toSet()
        st.mapPhotoRefs { ref -> ref.takeUnless { it.shareId in gone } }.copy(
            servers = rest,
            shares = st.shares.filterNot { it.id in gone },
            favorites = st.favorites.filter { it.substringBefore('|') !in gone },
            favoriteFolderPaths = st.favoriteFolderPaths.filterKeys { it.substringBefore('|') !in gone },
            seriesAudio = st.seriesAudio?.takeUnless { it.directory.substringBefore('|') in gone },
            lastShareId = st.lastShareId?.takeUnless { it in gone },
            smbFolderPaths = st.smbFolderPaths - gone,
            resume = st.resume.filterKeys { it.substringBefore('|') !in gone },
            watched = st.watched.filter { it.substringBefore('|') !in gone }.toSet(),
        )
    }

    fun serverForShare(share: Share): Server? = _state.value.servers.firstOrNull { share.isOn(it) }

    /** Шара, за которую ещё не заходили, — добавляем в «мои шары» (не в избранное). */
    fun rememberShare(server: Server, shareName: String) {
        val id = shareId(server.host, shareName)
        if (_state.value.shares.any { it.id == id }) return
        update { st ->
            st.copy(
                shares = st.shares + Share(
                    id = id, name = shareName, host = server.host, share = shareName,
                    domain = server.domain, user = server.user, password = server.password,
                ),
            )
        }
    }

    suspend fun addDeviceMedia(selection: List<android.net.Uri>, tree: Boolean): String = withContext(Dispatchers.IO) {
        val source = if (tree) media.tree(selection.single()) else {
            media.gallery(state.value.shares.find { it.kind == ShareKind.GALLERY }, selection)
        }
        update { it.copy(shares = it.shares.filterNot { old -> old.id == source.id } + source) }
        source.id
    }

    suspend fun disconnect(source: Share) = withContext(Dispatchers.IO) {
        require(source.local)
        update { it.dropSources(setOf(source.id)) }
        media.forget(source)
        photoStore.clear()
    }

    suspend fun unlinkPick(source: Share, path: String) = withContext(Dispatchers.IO) {
        require(source.kind == ShareKind.GALLERY)
        val pick = source.picks.single { it.name == path }
        updateShare(source.copy(picks = source.picks - pick))
        media.forget(source.copy(picks = listOf(pick)))
    }

    fun removeShare(id: String) = update { st ->
        st.mapPhotoRefs { ref -> ref.takeUnless { it.shareId == id } }.copy(
            seriesAudio = st.seriesAudio?.takeUnless { it.directory.substringBefore('|') == id },
            shares = st.shares.filterNot { it.id == id },
            favorites = st.favorites.filterNot { it.substringBefore('|') == id },
            favoriteFolderPaths = st.favoriteFolderPaths.filterKeys { it.substringBefore('|') != id },
            smbFolderPaths = st.smbFolderPaths - id,
            lastShareId = st.lastShareId?.takeUnless { it == id },
        )
    }

    fun updateShare(share: Share) = update { st ->
        st.copy(shares = st.shares.map { if (it.id == share.id) share else it })
    }

    fun forgetPath(shareId: String, path: String) = update { st ->
        val key = resumeKey(shareId, path)
        fun gone(k: String) = k == key || k.startsWith("$key/")
        val parent = path.substringBeforeLast('/', "")
        val lastGone = st.lastShareId == shareId && st.lastPath.isInFolder(path)
        val savedFolder = st.smbFolderPaths[shareId]
        st.mapPhotoRefs { ref -> ref.takeUnless { it.shareId == shareId && it.path.isInFolder(path) } }.copy(
            resume = st.resume.filterKeys { !gone(it) },
            watched = st.watched.filterNot(::gone).toSet(),
            favorites = st.favorites.filterNot(::gone),
            lastPath = if (lastGone) parent else st.lastPath,
            smbFolderPaths = if (savedFolder?.isInFolder(path) == true) {
                st.smbFolderPaths + (shareId to parent)
            } else st.smbFolderPaths,
            favoriteFolderPaths = st.favoriteFolderPaths
                .filterKeys { !gone(it) }
                .mapValues { (favorite, folder) ->
                    if (favorite.substringBefore('|') == shareId && folder.isInFolder(path)) parent else folder
                },
        )
    }

    fun toggleFavorite(key: String) = update { st ->
        val old = st.favorites
        val next = if (key in old) old - key else old + key
        val path = st.favoriteFolderPaths[key]
        if (key in old) undo.offer(undoList(old, next, { it.favorites }, {
            copy(favorites = it, favoriteFolderPaths = if (path == null) favoriteFolderPaths
                else favoriteFolderPaths + (key to path))
        }))
        st.copy(
            favorites = next,
            favoriteFolderPaths = st.favoriteFolderPaths - key,
        )
    }

    fun rememberPosition(channelKey: String?, shareId: String?, path: String, favoriteRoot: String? = null) = update {
        val favorite = favoriteRoot?.let { root -> shareId?.let { id -> favoriteKey(id, root) } }
        // Bookmarks (even a bookmarked share root) are independent entry points.
        if (favorite != null) {
            return@update if (favorite in it.favorites && path.isInFolder(favoriteRoot)) {
                it.copy(favoriteFolderPaths = it.favoriteFolderPaths + (favorite to path))
            } else it
        }
        it.copy(
            lastChannelKey = channelKey ?: it.lastChannelKey,
            lastShareId = shareId ?: it.lastShareId,
            lastPath = if (shareId != null) path else it.lastPath,
            smbFolderPaths = if (shareId != null) it.smbFolderPaths + (shareId to path) else it.smbFolderPaths,
        )
    }

    /** Drop only this shortcut and its preview. Ignore a late save from the stopped player. */
    @Synchronized
    internal fun dismissResumeCard(card: ResumeCard) {
        val primary = state.value.resumeCard == card
        if (!primary && (state.value.continueCount == 1 || card.key !in state.value.resume)) return
        undo.offer(RemovedItem(file = true) { st ->
            if (card.key !in st.resume) st else st.copy(
                resumeCard = if (primary && st.resumeCard == null) card else st.resumeCard,
                dismissedVideos = st.dismissedVideos - card.key)
        })
        fileSession++
        update { it.copy(resumeCard = if (primary) null else it.resumeCard,
            dismissedVideos = it.dismissedVideos.intersect(it.resume.keys) + card.key) }
    }

    /** Starting a file consumes the home shortcut, never another file's seek position. */
    @Synchronized
    internal fun beginFilePlayback(shareId: String? = null, path: String? = null): Long {
        if (pendingUndo.value?.file == true) undo.clear()
        fileSession++
        update { st ->
            if (shareId == null || path == null) st.copy(resumeCard = null)
            else {
                val key = resumeKey(shareId, path)
                val times = (st.viewedAt - key) + (key to System.currentTimeMillis())
                st.copy(resumeCard = null, viewedAt = if (times.size > 5000) times.toList().takeLast(5000).toMap() else times)
            }
        }
        return fileSession
    }

    @Synchronized
    internal fun saveResume(shareId: String, path: String, positionMs: Long, session: Long): ResumeCard? {
        if (positionMs <= 0 || session == 0L || session != fileSession) return null
        val key = resumeKey(shareId, path)
        val video = path.substringAfterLast('.').lowercase() in net.yukh.twinbox.smb.SmbItem.VIDEO_EXT
        update { st ->
            val card = if (!video) null else st.resumeCard?.takeIf {
                // Pause, Back and disposal can report slightly different timestamps.
                // beginFilePlayback clears this card as soon as playback resumes.
                it.key == key
            } ?: ResumeCard(key, kotlin.random.Random.nextLong())
            st.copy(
                resumeCard = card,
                dismissedVideos = st.dismissedVideos - key,
                resume = (st.resume - key) + (key to positionMs),
                watched = st.watched.filterNot { it == key || key.startsWith("$it/") }.toSet(),
            )
        }
        return state.value.resumeCard
    }

    fun markWatched(shareId: String?, path: String?) = update { st ->
        val key = resumeKey(shareId, path)
        val next = st.copy(resume = st.resume - key, watched = st.watched + key)
        val folder = path?.substringBeforeLast('/', "").orEmpty()
        val share = st.shares.firstOrNull { it.id == shareId && !it.local }
        if (share == null || folder.isEmpty()) return@update next
        val children = media.cached(share, folder) ?: return@update next
        next.withFolderWatch(share.id, folder, children) { media.cached(share, it) }
    }

    internal fun refreshFolderWatch(share: Share, folder: String, items: List<SmbItem>) {
        if (share.local || folder.isEmpty()) return
        update { st ->
            if (st.shares.none { it.id == share.id }) st
            else st.withFolderWatch(share.id, folder, items) { media.cached(share, it) }
        }
    }

    fun clearResume(shareId: String?, path: String?) = update { st ->
        st.copy(resume = st.resume - resumeKey(shareId, path))
    }

    fun setSmbWatched(shareId: String, path: String, allPaths: Set<String>, watched: Boolean) = update { state ->
        val key = resumeKey(shareId, path)
        fun within(candidate: String) = candidate == key || candidate.startsWith("$key/")
        val updated = if (watched) {
            state.watched + allPaths.map { resumeKey(shareId, it) }
        } else {
            state.watched.filterNot { within(it) || key.startsWith("$it/") }.toSet()
        }
        state.copy(watched = updated, resume = state.resume.filterKeys { !within(it) })
    }

    fun resumePosition(shareId: String?, path: String?): Long =
        _state.value.resume[resumeKey(shareId, path)] ?: 0L

    /**
     * Плейлисты и программа. Кнопка в настройках и запуск приложения зовут с force=true:
     * кэш с диска не подменяет свежую загрузку.
     */
    suspend fun sync(force: Boolean) {
        if (!syncLock.tryLock()) return
        try {
            _sync.value = SyncState(running = true, text = appText(R.string.refreshing_playlists), failed = false)
            if (_state.value.playlists.isNotEmpty()) {
                showCachedChannels(_state.value.playlists)
                restoreGuide()
                if (!awaitNetwork()) {
                    errors.record(Problem.PLAYLIST)
                    _sync.value = SyncState(text = appText(R.string.no_network_connection), failed = true)
                    return
                }
            }
            val playlistError = runCatching { refreshPlaylists(force) }.exceptionOrNull()?.let(::shortSyncError)
            _sync.value = SyncState(running = true, text = appText(R.string.refreshing_guide), phase = SyncPhase.GUIDE)
            val epgError = runCatching { refreshEpg(force) }.exceptionOrNull()?.let(::shortSyncError)
            if (playlistError != null) errors.record(Problem.PLAYLIST)
            if (epgError != null) errors.record(Problem.GUIDE)
            val failed = playlistError != null || epgError != null || _epg.value.channels.isEmpty()
            val text = when {
                playlistError != null && epgError != null -> "$playlistError · $epgError"
                playlistError != null -> playlistError
                epgError != null -> epgError
                _epg.value.channels.isEmpty() -> appText(R.string.playlists_refreshed_guide_unavailable)
                else -> appText(R.string.refreshed) + SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())
            }
            if (failed) Log.w(TAG, text)
            _sync.value = SyncState(running = false, text = text, failed = failed)
        } finally {
            syncLock.unlock()
            scheduleRefresh()
        }
    }

    private suspend fun showCachedChannels(playlists: List<Playlist>) {
        if (_channels.value.isNotEmpty()) return
        val warm = playlists.flatMap { playlistLoader.cachedChannels(it.id) }
        if (warm.isNotEmpty()) _channels.value = M3u.dedupe(warm)
    }

    private suspend fun awaitNetwork(): Boolean {
        val manager = connectivity ?: return true
        if (manager.activeNetwork != null) return true
        _sync.value = SyncState(running = true, text = appText(R.string.refreshing_playlists_waiting_for_a_connection))
        return withTimeoutOrNull(45_000L) {
            while (manager.activeNetwork == null) delay(500L)
            true
        } ?: false
    }

    private suspend fun <T> retryDns(load: suspend () -> T): T {
        for (pause in listOf(1_000L, 2_000L, 4_000L)) {
            try {
                return load()
            } catch (_: UnknownHostException) {
                delay(pause)
            } catch (_: NoRouteToHostException) {
                delay(pause)
            }
        }
        return load()
    }

    /** Загрузить каналы всех плейлистов. force=false — свежий кэш с диска, старше 6 часов качаем снова. */
    suspend fun refreshPlaylists(force: Boolean) = withContext(Dispatchers.IO) {
        val playlists = _state.value.playlists
        if (playlists.isEmpty()) throw IllegalStateException(appText(R.string.no_playlist_added))
        val all = mutableListOf<TvChannel>()
        var localGuide = ""
        var foundGuide = ""
        val errors = mutableListOf<String>()
        val now = System.currentTimeMillis()
        showCachedChannels(playlists)
        for (pl in playlists) {
            val cached = playlistLoader.cachedChannels(pl.id)
            val stale = pl.loadedAt == 0L || now - pl.loadedAt !in 0L until state.value.playlistHours * 3600_000L
            val loaded = if (!force && cached.isNotEmpty() && !stale) null else runCatching { retryDns { playlistLoader.fetch(pl) } }
            val channels = loaded?.getOrNull()?.channels ?: cached
            if (loaded != null) {
                val error = loaded.exceptionOrNull()
                if (error != null) {
                    val message = shortSyncError(error)
                    errors += message
                    update { st ->
                        st.copy(playlists = st.playlists.map {
                            if (it.id == pl.id) it.copy(error = message) else it
                        })
                    }
                } else {
                    playlistLoader.saveCached(pl.id, channels)
                    val parsed = loaded.getOrNull()!!
                    if (localGuide.isBlank()) localGuide = parsed.localGuide
                    if (foundGuide.isBlank()) foundGuide = parsed.epgUrl
                    update { st ->
                        st.copy(
                            epgUrl = st.epgUrl.ifBlank { foundGuide },
                            playlists = st.playlists.map {
                                if (it.id == pl.id) it.copy(
                                    channelCount = channels.size,
                                    loadedAt = System.currentTimeMillis(),
                                    error = "",
                                    isXtream = parsed.isXtream,
                                ) else it
                            },
                        )
                    }
                }
            }
            all += channels
        }
        _channels.value = M3u.dedupe(all)
        if (localGuide.isNotBlank()) playlistLoader.saveLastGuide(localGuide)
        if (errors.isNotEmpty()) throw IllegalStateException(errors.first())
    }

    /**
     * XMLTV. Сначала адрес из настроек, затем x-tvg-url плейлиста, затем x-tvg-loc.
     * Несколько адресов через «|» пробуем по очереди. При ручном обновлении интервал не учитывается.
     */
    suspend fun refreshEpg(force: Boolean) = withContext(Dispatchers.IO) {
        epgLock.withLock {
            val urls = guideUrls()
            if (urls.isEmpty()) throw IllegalStateException(appText(R.string.no_guide_url))
            val key = guideKey(urls)
            if (activeGuideKey != key) {
                _epg.value = Epg.EMPTY
                activeGuideKey = key
            }
            val current = _epg.value
            if (!force && current.channels.isNotEmpty() && System.currentTimeMillis() - current.loadedAt in 0L until state.value.guideHours * 3600_000L) {
                return@withLock
            }
            val keys = _channels.value.flatMap(M3u::epgKeys).toSet()
            if (keys.isEmpty()) throw IllegalStateException(appText(R.string.no_channels_for_the_guide))
            var lastError = appText(R.string.could_not_download_the_guide)
            for (url in urls) {
                val parsed = runCatching { retryDns { playlistLoader.fetchEpg(url, keys) } }.getOrElse {
                    lastError = shortSyncError(it)
                    null
                } ?: continue
                if (parsed.channels.isEmpty()) {
                    lastError = appText(R.string.the_guide_has_no_listings_for)
                    continue
                }
                _epg.value = parsed
                guideCache.save(key, parsed)
                return@withLock
            }
            if (current.channels.isNotEmpty()) {
                throw IllegalStateException(appText(R.string.showing_saved_guide_1_s, lastError))
            }
            throw IllegalStateException(lastError)
        }
    }

    private suspend fun guideUrls(): List<String> {
        val raw = listOf(
            _state.value.epgUrl,
            playlistLoader.lastEpgUrl(),
            playlistLoader.lastGuideUrl(),
        )
        return raw.flatMap { it.split('|', '\n', '\r') }
            .map { it.trim() }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()
    }

    private fun shortSyncError(error: Throwable): String {
        if (error is CancellationException) throw error
        return (error.message ?: appText(R.string.download_error)).lineSequence().first().take(140)
    }

    private companion object {
        const val TAG = "Twinbox"
    }
}

/** Что сейчас делает кнопка «Обновить плейлисты и программу» и автообновление при запуске. */
enum class SyncPhase { PLAYLISTS, GUIDE }

data class SyncState(
    val running: Boolean = false,
    val text: String = "",
    val failed: Boolean = false,
    val phase: SyncPhase = SyncPhase.PLAYLISTS,
) {
    fun updatingPlaylists() = running && phase == SyncPhase.PLAYLISTS
    fun updatingGuide() = running && phase == SyncPhase.GUIDE
}
