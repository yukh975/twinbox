package net.yukh.twinbox

import kotlinx.coroutines.flow.distinctUntilChanged

import kotlinx.coroutines.flow.map

import net.yukh.twinbox.ui.common.TvAmbient
import net.yukh.twinbox.update.NoticeCheck
import net.yukh.twinbox.update.ReleaseNotices
import net.yukh.twinbox.update.ReleaseNotice
import net.yukh.twinbox.ui.common.TvAmbientHost
import net.yukh.twinbox.ui.common.AmbientDialogKeys
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import net.yukh.twinbox.iptv.lastPlayable
import net.yukh.twinbox.ui.settings.ChoiceScreen
import net.yukh.twinbox.ui.settings.HomeSectionsScreen
import net.yukh.twinbox.ui.settings.sortLabel
import net.yukh.twinbox.ui.settings.audioLabel
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.data.HomeSection
import net.yukh.twinbox.data.START_SECTIONS
import net.yukh.twinbox.data.visibleStart
import net.yukh.twinbox.data.FileBehavior
import net.yukh.twinbox.ui.settings.startLabel
import net.yukh.twinbox.ui.settings.behaviorLabel
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.AutoFocus
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.favoriteStartPath
import net.yukh.twinbox.data.smbStartPath
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.IPTV_BUFFER_OPTIONS
import net.yukh.twinbox.data.SMB_BUFFER_OPTIONS
import net.yukh.twinbox.data.iptvBufferSeconds
import net.yukh.twinbox.iptv.PlaylistLink
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.ui.network.DlnaBrowserScreen
import net.yukh.twinbox.ui.network.DlnaBrowserState
import net.yukh.twinbox.ui.network.OpenLinkScreen
import net.yukh.twinbox.ui.home.HomeScreen
import net.yukh.twinbox.ui.iptv.AddPlaylistScreen
import net.yukh.twinbox.ui.iptv.ChannelListScreen
import net.yukh.twinbox.ui.iptv.GuideScreen
import net.yukh.twinbox.ui.player.PlayerScreen
import net.yukh.twinbox.ui.player.VideoQueue
import net.yukh.twinbox.ui.settings.AboutScreen
import net.yukh.twinbox.ui.settings.BufferScreen
import net.yukh.twinbox.ui.settings.EpgScreen
import net.yukh.twinbox.ui.settings.LanguageScreen
import net.yukh.twinbox.ui.settings.SettingsScreen
import net.yukh.twinbox.ui.settings.SettingsPage
import net.yukh.twinbox.ui.settings.SettingsDetail
import net.yukh.twinbox.ui.settings.watchedLabel
import net.yukh.twinbox.data.WATCHED_BEFORE_END
import net.yukh.twinbox.data.watchedThreshold
import net.yukh.twinbox.ui.settings.VideoViewModeScreen
import net.yukh.twinbox.ui.smb.AddServerScreen
import net.yukh.twinbox.ui.smb.ServerListScreen
import net.yukh.twinbox.ui.smb.ServerSharesScreen
import net.yukh.twinbox.ui.smb.SmbBrowserScreen
import net.yukh.twinbox.ui.photos.*
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.common.tvSafeAreaPadding
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.TwinboxTheme
import net.yukh.twinbox.ui.update.UpdateScreen
import net.yukh.twinbox.update.ApkInstaller
import net.yukh.twinbox.update.UpdateChecker

class MainActivity : ComponentActivity() {
    val incomingLink = mutableStateOf<String?>(null)

    override fun attachBaseContext(newBase: Context) {
        super.attachBaseContext(AppLanguage.localizedContext(newBase))
    }

    internal fun selectLanguage(language: AppLanguage) {
        if (language == AppLanguage.current(this)) return
        language.save(this)
        recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        net.yukh.twinbox.iptv.Reminders.open(this, intent)
        handleView(intent)
        if (BuildConfig.SELF_UPDATE) ApkInstaller.handleStatus(this, intent)
    }

    private fun handleView(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val data = intent.dataString ?: return
        PlaylistLink.find(data)?.let { incomingLink.value = it }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("incomingLink", incomingLink.value)
    }

    private var ambient: TvAmbient? = null

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean =
        ambient?.consume(event) == true || super.dispatchKeyEvent(event)

    override fun onStop() {
        ambient?.cancelNavigation()
        (application as TwinboxApp).repo.parental.lock()
        super.onStop()
    }

    override fun onDestroy() {
        ambient?.let { unregisterReceiver(it) }
        super.onDestroy()
    }

    internal var allowAutoPlay = false
    override fun onUserInteraction() {
        super.onUserInteraction()
        allowAutoPlay = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        allowAutoPlay = savedInstanceState == null && intent.action == Intent.ACTION_MAIN
        if (savedInstanceState == null) {
            handleView(intent)
        } else {
            incomingLink.value = savedInstanceState.getString("incomingLink")
        }
        super.onCreate(savedInstanceState)
        appResources = resources
        if (savedInstanceState == null) net.yukh.twinbox.iptv.Reminders.open(this, intent)
        // ответ установщика, если приложение перезапущено им после обновления
        if (BuildConfig.SELF_UPDATE) ApkInstaller.handleStatus(this, intent)
        requestedOrientation = if (isTvContext(this)) {
            ambient = TvAmbient().also { it.register(this) }
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        if (BuildConfig.GOOGLE_PLAY) {
            // Twinbox keeps its dark background even when Android uses a light theme.
            val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        } else {
            enableEdgeToEdge()
        }
        val repo = (application as TwinboxApp).repo
        if (repo.state.value.playlists.isNotEmpty()) repo.notePlaylistSync()
        lifecycleScope.launch(Dispatchers.IO) {
            repo.importPlaylistFile()
            runCatching { repo.sync(force = false) }
            while (true) {
                delay(3600_000L)
                runCatching { repo.sync(force = false) }
            }
        }
        setContent {
            val proxy = remember { SmbProxy() }
            val updater = remember { UpdateChecker(applicationContext) }
            var hasUpdate by remember { mutableStateOf(false) }
            var openUpdate by remember { mutableStateOf(false) }
            val lifecycle = LocalLifecycleOwner.current.lifecycle
            val notices = remember { if (BuildConfig.GOOGLE_PLAY) ReleaseNotices(applicationContext) else null }
            val release = notices?.available?.collectAsStateWithLifecycle()
            if (notices != null) LaunchedEffect(lifecycle, notices) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { notices.monitor(applicationContext) }
            }
            // Уход с экрана на ТВ чаще оставляет процесс живым. Проверяем GitHub
            // каждый раз, когда приложение снова видно, а не только при холодном старте.
            if (BuildConfig.SELF_UPDATE) LaunchedEffect(lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    if (!repo.state.value.autoUpdate) return@repeatOnLifecycle
                    updater.markChecked()
                    val available = updater.check() is UpdateChecker.Result.Available
                    hasUpdate = available
                    if (available) openUpdate = true
                }
            }
            val textScale by remember(repo) { repo.state.map { it.interfaceScale }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(repo.state.value.interfaceScale)
            val navigationSounds by remember(repo) { repo.state.map { it.navigationSounds }.distinctUntilChanged() }
                .collectAsStateWithLifecycle(repo.state.value.navigationSounds)
            TwinboxTheme(textScale) {
                TvAmbientHost(ambient, navigationSounds) {
                    Box(Modifier.fillMaxSize()) {
                        AppNavHost(
                            repo, proxy, updater,
                            release = { release?.value },
                            checkRelease = { checkNotNull(notices).checkNow() },
                            notices = notices,
                            updateAvailable = hasUpdate,
                            openUpdate = openUpdate,
                            onOpenUpdate = { openUpdate = true },
                            onUpdateOpened = { openUpdate = false },
                        )
                        val action by repo.pendingUndo.collectAsStateWithLifecycle()
                        action?.let { removal ->
                            PillButton(appText(R.string.undo_removal), { repo.undoRemoval(removal) },
                                Modifier.align(Alignment.BottomCenter).padding(24.dp))
                        }
                    }
                }
            }
        }
    }
}

object Routes {
    const val IPTV_OPTIONS = "iptv-options"
    const val START_SECTION = "start-section"
    const val FILE_BEHAVIOR = "file-behavior"
    const val APPEARANCE = "appearance"
    const val STORAGE = "storage"
    const val HOME_SECTIONS = "home-sections"
    const val AUDIO_DELAY = "audio-delay"
    const val FAVORITE_ORDER = "favorite-order"
    const val AUDIO_LANGUAGE = "audio-language"
    const val SMB_SORT = "smb-sort"
    const val HOME = "home"
    const val TV = "tv"
    const val GUIDE = "guide"
    const val DEVICE = "device"
    const val GOOGLE_PHOTOS = "google-photos"
    const val SMB = "smb"
    const val DLNA = "dlna"
    const val OPEN_LINK = "open-link"
    const val PHOTO_VIEWER = "photos"
    const val PHOTO_SETTINGS = "settings/photos"
    const val PLAY_ALL = "play-all"
    const val NETWORK_PLAYER = "network-player"
    const val SETTINGS = "settings"
    const val WATCHED_THRESHOLD = "settings/watched-threshold"
    const val ABOUT = "about"
    const val LANGUAGE = "settings/language"
    const val BACKUP = "settings/backup"
    const val ADD_SERVER = "smb/add"
    const val EDIT_SERVER = "smb/edit/{arg}"
    const val SERVER_SHARES = "server/{arg}"
    const val BROWSE = "browse/{arg}"
    const val PLAYER = "player/{arg}"
    const val ADD_PLAYLIST = "playlist/add"
    const val UPDATE = "update"
    const val EPG = "epg"
    const val IPTV_BUFFER = "settings/iptv-buffer"
    const val SMB_BUFFER = "settings/smb-buffer"
    const val VIDEO_VIEW_MODE = "settings/video-view-mode"

    fun editServer(serverId: String) = "smb/edit/" + pack(serverId)
    fun serverShares(serverId: String) = "server/" + pack(serverId)
    fun browse(shareId: String, favoriteRoot: String? = null) =
        "browse/" + if (favoriteRoot == null) pack(shareId) else pack(shareId, "favorite", favoriteRoot)
    fun channel(channelId: String, automatic: Boolean = false) = "player/" + pack("ch", channelId, if (automatic) "auto" else "")
    fun file(shareId: String, path: String) = "player/" + pack("file", shareId, path)

    // Navigation сама раскодирует аргумент пути и портит '+', '%' и пробелы в именах файлов.
    private const val B64 = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING

    private fun pack(vararg parts: String): String =
        Base64.encodeToString(parts.joinToString("\u0000").toByteArray(), B64)

    fun args(entry: NavBackStackEntry): List<String> {
        val raw = entry.arguments?.getString("arg").orEmpty()
        val parts = runCatching { String(Base64.decode(raw, B64)).split('\u0000') }.getOrDefault(emptyList())
        return parts + List(3) { "" }
    }
}

@Composable
fun AppNavHost(
    repo: AppRepo,
    proxy: SmbProxy,
    updater: UpdateChecker,
    updateAvailable: Boolean = false,
    openUpdate: Boolean = false,
    onOpenUpdate: () -> Unit = {},
    onUpdateOpened: () -> Unit = {},
    release: () -> ReleaseNotice? = { null },
    checkRelease: suspend () -> NoticeCheck,
    notices: ReleaseNotices? = null,
) {
    val nav = rememberNavController()
    val dlnaBrowser = remember { DlnaBrowserState() }
    var playAll by remember { mutableStateOf<VideoQueue?>(null) }
    var photos by remember { mutableStateOf<PhotoRequest?>(null) }
    fun viewPhotos(request: PhotoRequest) {
        photos = request
        nav.navigate(Routes.PHOTO_VIEWER) { launchSingleTop = true }
    }
    var networkMedia by remember { mutableStateOf<NetworkMedia?>(null) }
    fun playNetworkMedia(media: NetworkMedia) {
        networkMedia = media
        nav.navigate(Routes.NETWORK_PLAYER)
    }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as? MainActivity
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    if (activity != null && !isTvContext(activity) &&
        (route == Routes.PLAYER || route == Routes.NETWORK_PLAYER || route == Routes.PLAY_ALL)) {
        // One effect spans channel/file changes so the bars never flash between players.
        DisposableEffect(activity) {
            val previous = activity.requestedOrientation
            val window = activity.window
            val bars = WindowCompat.getInsetsController(window, window.decorView)
            val behavior = bars.systemBarsBehavior
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            onDispose {
                bars.show(WindowInsetsCompat.Type.systemBars())
                bars.systemBarsBehavior = behavior
                activity.requestedOrientation = previous
            }
        }
    }
    val incomingLink = activity?.incomingLink?.value
    val refreshAll: () -> Unit = {
        if (!repo.sync.value.running) {
            repo.notePlaylistSync()
            scope.launch(Dispatchers.IO) { runCatching { repo.sync(force = true) } }
        }
    }
    LaunchedEffect(openUpdate) {
        if (!BuildConfig.SELF_UPDATE || !openUpdate) return@LaunchedEffect
        nav.navigate(Routes.UPDATE) { launchSingleTop = true }
        onUpdateOpened()
    }
    val reduceMotion by remember(repo) { repo.state.map { it.reduceMotion }.distinctUntilChanged() }
        .collectAsStateWithLifecycle(repo.state.value.reduceMotion)
    NavHost(nav, startDestination = Routes.HOME,
        enterTransition = { if (reduceMotion) androidx.compose.animation.EnterTransition.None else androidx.compose.animation.fadeIn() },
        exitTransition = { if (reduceMotion) androidx.compose.animation.ExitTransition.None else androidx.compose.animation.fadeOut() },
    ) {
        menuDestination(Routes.HOME) { entry ->
            val homeState by repo.state.collectAsStateWithLifecycle()
            var exiting by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler(enabled = homeState.confirmExit) { exiting = true }
            if (exiting) {
                val focus = remember { androidx.compose.ui.focus.FocusRequester() }
                androidx.compose.material3.AlertDialog(
                    onDismissRequest = { exiting = false },
                    title = { androidx.compose.material3.Text(appText(R.string.exit_prompt)) },
                    confirmButton = {
                        AmbientDialogKeys()
                        AutoFocus(focus)
                        PillButton(appText(R.string.exit_action), { activity?.finish() }, focusRequester = focus)
                    },
                    dismissButton = { PillButton(appText(R.string.cancel), { exiting = false }) },
                )
            }
            LaunchedEffect(entry) {
                if (activity == null || !activity.allowAutoPlay) return@LaunchedEffect
                val initial = repo.state.value
                val name = initial.recentChannels.firstOrNull()
                if (incomingLink != null || openUpdate) {
                    activity.allowAutoPlay = false
                    return@LaunchedEffect
                }
                initial.frameRequest(automatic = true)?.let { request ->
                    activity.allowAutoPlay = false
                    viewPhotos(request)
                    return@LaunchedEffect
                }
                val channel = if (initial.autoPlayLast && name != null && HomeSection.IPTV !in initial.hiddenSections) {
                    withTimeoutOrNull(12_000) { repo.channels.first { it.isNotEmpty() } }
                        ?.lastPlayable(name, initial.lastChannelKey)
                } else null
                val canStart = activity.allowAutoPlay
                activity.allowAutoPlay = false
                if (!canStart || nav.currentBackStackEntry != entry || activity.incomingLink.value != null ||
                    !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
                if (channel == null) {
                    val route = when (initial.visibleStart()) {
                        HomeSection.IPTV -> Routes.TV
                        HomeSection.GUIDE -> Routes.GUIDE
                        HomeSection.DEVICE -> Routes.DEVICE
                        HomeSection.SMB -> Routes.SMB
                        HomeSection.DLNA -> Routes.DLNA
                        HomeSection.LINK -> Routes.OPEN_LINK
                        else -> return@LaunchedEffect
                    }
                    nav.navigate(route)
                    return@LaunchedEffect
                }
                repo.setChannelGroup(channel.group)
                nav.navigate(Routes.channel(channel.id, automatic = true))
            }
            HomeScreen(
                repo,
                onTv = { nav.navigate(Routes.TV) },
                onGuide = { nav.navigate(Routes.GUIDE) },
                onDevice = { nav.navigate(Routes.DEVICE) },
                onFrame = ::viewPhotos,
                onSmb = { nav.navigate(Routes.SMB) },
                onDlna = { nav.navigate(Routes.DLNA) },
                onOpenLink = { nav.navigate(Routes.OPEN_LINK) },
                onSettings = { nav.navigate(Routes.SETTINGS) },
                onAbout = { nav.navigate(Routes.ABOUT) },
                onPlayChannel = { ch ->
                    repo.rememberPosition(ch.id, null, "")
                    nav.navigate(Routes.channel(ch.id))
                },
                incomingLink = incomingLink,
                onLinkConsumed = { activity?.incomingLink?.value = null },
                release = release,
                updateAvailable = updateAvailable,
                onOpenUpdate = onOpenUpdate,
                onResumeFile = { id, path -> nav.navigate(Routes.file(id, path)) },
                onOpenShare = { shareId, path ->
                    nav.navigate(Routes.browse(shareId, favoriteRoot = path))
                },
                onImported = { url ->
                    repo.addPlaylist(PlaylistLink.defaultName(url), url)
                    refreshAll()
                },
            )
        }
        menuDestination(Routes.TV) {
            ChannelListScreen(repo, refreshAll) { channel ->
                repo.rememberPosition(channel.id, null, "")
                nav.navigate(Routes.channel(channel.id))
            }
        }
        menuDestination(Routes.GUIDE) {
            GuideScreen(repo, ::playNetworkMedia) { channel ->
                repo.rememberPosition(channel.id, null, "")
                nav.navigate(Routes.channel(channel.id))
            }
        }
        menuDestination(Routes.DEVICE) {
            net.yukh.twinbox.ui.device.DeviceScreen(repo, onGoogle = { nav.navigate(Routes.GOOGLE_PHOTOS) }) {
                nav.navigate(Routes.browse(it))
            }
        }
        composable(Routes.GOOGLE_PHOTOS) { entry ->
            net.yukh.twinbox.ui.device.GooglePhotosScreen(repo, proxy) {
                if (nav.currentBackStackEntry == entry) nav.popBackStack()
            }
        }
        menuDestination(Routes.SMB) {
            ServerListScreen(
                repo,
                onOpenServer = { nav.navigate(Routes.serverShares(it.id)) },
            )
        }
        menuDestination(Routes.ADD_SERVER) {
            AddServerScreen(
                repo = repo,
                onDone = { server ->
                    nav.navigate(Routes.serverShares(server.id)) {
                        popUpTo(Routes.ADD_SERVER) { inclusive = true }
                    }
                },
                onCancel = { nav.popBackStack() },
            )
        }
        menuDestination(Routes.SERVER_SHARES) { entry ->
            val id = Routes.args(entry)[0]
            val state by repo.state.collectAsStateWithLifecycle()
            val server = state.servers.firstOrNull { it.id == id }
            if (server == null) {
                LeaveIfCurrent(nav, entry)
            } else {
                ServerSharesScreen(
                    repo = repo,
                    server = server,
                    onOpen = { shareId -> nav.navigate(Routes.browse(shareId)) },
                    onEdit = { nav.navigate(Routes.editServer(server.id)) },
                    onDeleted = { nav.popBackStack() },
                )
            }
        }
        menuDestination(Routes.EDIT_SERVER) { entry ->
            val id = Routes.args(entry)[0]
            val server = remember { repo.state.value.servers.firstOrNull { it.id == id } }
            if (server == null) {
                LeaveIfCurrent(nav, entry)
            } else {
                AddServerScreen(
                    repo = repo,
                    existing = server,
                    onDone = { nav.popBackStack() },
                    onCancel = { nav.popBackStack() },
                )
            }
        }
        menuDestination(Routes.BROWSE) { entry ->
            val (shareId, source, folder) = Routes.args(entry)
            val favoriteRoot = folder.takeIf { source == "favorite" }
            val startPath = remember(entry) {
                val state = repo.state.value
                if (favoriteRoot != null) state.favoriteStartPath(shareId, favoriteRoot)
                else state.smbStartPath(shareId)
            }
            SmbBrowserScreen(
                repo, shareId, startPath, favoriteRoot,
                onPhotos = ::viewPhotos,
                onPlay = { path -> nav.navigate(Routes.file(shareId, path)) },
                onPlayAll = { playAll = it; nav.navigate(Routes.PLAY_ALL) },
                onBack = { nav.popBackStack() },
            )
        }
        composable(Routes.PHOTO_VIEWER) { photoEntry ->
            val request = photos
            if (request == null) LeaveIfCurrent(nav, photoEntry)
            else PhotoViewer(repo, proxy, request) {
                if (nav.currentBackStackEntry == photoEntry) nav.popBackStack()
            }
        }
        menuDestination(Routes.SETTINGS) { SettingsScreen(nav) }
        for (page in SettingsPage.entries) {
            menuDestination(page.route) {
                SettingsDetail(page, repo, nav, ::viewPhotos, refreshAll)
            }
        }
        menuDestination(Routes.WATCHED_THRESHOLD) {
            ChoiceScreen(appText(R.string.watched_threshold), WATCHED_BEFORE_END,
                repo.state.value.watchedThreshold(), ::watchedLabel) {
                repo.setWatchedThreshold(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.IPTV_OPTIONS) { net.yukh.twinbox.ui.settings.IptvOptions(repo) }
        menuDestination(Routes.APPEARANCE) { net.yukh.twinbox.ui.settings.AppearanceScreen(repo) }
        menuDestination(Routes.START_SECTION) {
            val state = repo.state.value
            ChoiceScreen(appText(R.string.startup_section), listOf(null) + START_SECTIONS.filterNot { it in state.hiddenSections },
                state.visibleStart(), ::startLabel) {
                repo.setStartSection(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.FILE_BEHAVIOR) {
            ChoiceScreen(appText(R.string.file_behavior), FileBehavior.entries, repo.state.value.fileBehavior, ::behaviorLabel) {
                repo.setFileBehavior(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.STORAGE) { net.yukh.twinbox.ui.settings.StorageScreen(repo) }
        menuDestination(Routes.HOME_SECTIONS) { HomeSectionsScreen(repo) }
        menuDestination(Routes.SMB_SORT) {
            ChoiceScreen(appText(R.string.smb_sort), listOf(SmbOrder.NAME, SmbOrder.DATE, SmbOrder.SIZE), repo.state.value.smbOrder, ::sortLabel) {
                repo.setSmbOrder(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.AUDIO_DELAY) {
            ChoiceScreen(appText(R.string.sync_audio), (-1000..1000 step 50).toList(),
                repo.state.value.audioDelayMs.coerceIn(-1000, 1000) / 50 * 50,
                { net.yukh.twinbox.ui.settings.audioDelayLabel(it) }) {
                repo.setAudioDelay(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.FAVORITE_ORDER) { net.yukh.twinbox.ui.settings.FavoriteOrderScreen(repo) }
        menuDestination(Routes.AUDIO_LANGUAGE) {
            val languages = listOf("", "ru", "en", "zh", "de", "fr", "es", "it", "ja", "ko", "uk", "hy")
            ChoiceScreen(appText(R.string.preferred_audio), languages, repo.state.value.preferredAudio, ::audioLabel) {
                repo.setPreferredAudio(it)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.LANGUAGE) {
            LanguageScreen(
                language = AppLanguage.current(LocalContext.current),
                onSelect = { activity?.selectLanguage(it) },
            )
        }
        menuDestination(Routes.ABOUT) {
            AboutScreen(repo, release(), checkRelease, notices) { nav.navigate(Routes.UPDATE) }
        }
        menuDestination(Routes.BACKUP) {
            net.yukh.twinbox.ui.settings.BackupScreen(repo) { nav.popBackStack() }
        }
        menuDestination(Routes.IPTV_BUFFER) {
            BufferScreen(
                title = appText(R.string.iptv_buffer),
                current = repo.state.value.iptvBufferSeconds(),
                options = IPTV_BUFFER_OPTIONS,
                description = appText(R.string.a_larger_buffer_can_increase_the),
            ) { seconds ->
                repo.setIptvBufferSec(seconds)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.SMB_BUFFER) {
            BufferScreen(
                title = appText(R.string.smb_file_buffer),
                current = repo.state.value.bufferSec,
                options = SMB_BUFFER_OPTIONS,
            ) { seconds ->
                repo.setBufferSec(seconds)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.VIDEO_VIEW_MODE) {
            VideoViewModeScreen(repo.state.value.videoViewMode) { mode ->
                repo.setVideoViewMode(mode)
                nav.popBackStack()
            }
        }
        menuDestination(Routes.EPG) {
            EpgScreen(
                initial = repo.state.value.epgUrl,
                onSave = { url -> repo.setEpgUrl(url); refreshAll() },
                onBack = { nav.popBackStack() },
            )
        }
        if (BuildConfig.SELF_UPDATE) menuDestination(Routes.UPDATE) {
            UpdateScreen(
                checker = updater,
                autoCheck = repo.state.value.autoUpdate,
                onDismiss = { nav.popBackStack() },
            )
        }
        menuDestination(Routes.ADD_PLAYLIST) {
            AddPlaylistScreen(
                onDone = { nav.popBackStack() },
                onCancel = { nav.popBackStack() },
                onImport = { link ->
                    repo.addPlaylist(PlaylistLink.defaultName(link), link)
                    refreshAll()
                },
            )
        }
        menuDestination(Routes.OPEN_LINK) { entry ->
            val draft = androidx.lifecycle.ViewModelProvider(entry)[net.yukh.twinbox.ui.network.LinkDraft::class.java]
            OpenLinkScreen(draft, onPlay = ::playNetworkMedia, onBack = { nav.popBackStack() })
        }
        menuDestination(Routes.DLNA) {
            DlnaBrowserScreen(dlnaBrowser, onPlay = ::playNetworkMedia)
        }
        composable(Routes.PLAY_ALL) { entry ->
            val queue = playAll
            if (queue == null) LeaveIfCurrent(nav, entry)
            else androidx.compose.runtime.key(queue.generation) {
                PlayerScreen(
                    repo = repo, proxy = proxy, channelId = null,
                    shareId = queue.shareId, smbPath = queue.current, queue = queue,
                    onExit = {
                        if (nav.currentBackStackEntry?.id == entry.id) {
                            nav.popBackStack()
                            playAll = null
                        }
                    },
                    onSwitchChannel = {}, onNext = {},
                )
            }
        }
        composable(Routes.NETWORK_PLAYER) { entry ->
            val media = networkMedia
            if (media == null) {
                LeaveIfCurrent(nav, entry)
            } else {
                PlayerScreen(
                    repo = repo,
                    proxy = proxy,
                    channelId = null,
                    shareId = null,
                    smbPath = null,
                    networkMedia = media,
                    onExit = {
                        if (nav.currentBackStackEntry?.id == entry.id) {
                            nav.popBackStack()
                            networkMedia = null
                        }
                    },
                    onSwitchChannel = {},
                    onNext = {},
                )
            }
        }
        composable(Routes.PLAYER) { entry ->
            val (kind, id, path) = Routes.args(entry)
            PlayerScreen(
                repo = repo,
                proxy = proxy,
                channelId = id.takeIf { kind == "ch" && it.isNotBlank() },
                automatic = kind == "ch" && path == "auto",
                shareId = id.takeIf { kind == "file" && it.isNotBlank() },
                smbPath = path.takeIf { kind == "file" && it.isNotBlank() },
                onExit = {
                    if (nav.currentBackStackEntry?.id == entry.id && !nav.popBackStack()) {
                        nav.navigate(Routes.HOME) { popUpTo(0) }
                    }
                },
                onSwitchChannel = { c ->
                    repo.rememberPosition(c.id, null, "")
                    nav.navigate(Routes.channel(c.id)) { popUpTo(Routes.PLAYER) { inclusive = true } }
                },
                onNext = { next ->
                    nav.navigate(Routes.file(id, next)) { popUpTo(Routes.PLAYER) { inclusive = true } }
                },
            )
        }
    }
    net.yukh.twinbox.ui.iptv.ReminderObserver(repo) { channel ->
        activity?.allowAutoPlay = false
        repo.rememberPosition(channel.id, null, "")
        val current = nav.currentBackStackEntry?.destination?.route
        nav.navigate(Routes.channel(channel.id)) {
            // Returning from live TV must not restart a previous file or slideshow.
            if (current == Routes.PLAYER || current == Routes.NETWORK_PLAYER ||
                current == Routes.PLAY_ALL || current == Routes.PHOTO_VIEWER) {
                popUpTo(current) { inclusive = true }
            }
        }
    }
}

private fun NavGraphBuilder.menuDestination(
    route: String,
    content: @Composable (NavBackStackEntry) -> Unit,
) {
    composable(route) { entry ->
        Box(Modifier.fillMaxSize().background(Bg).tvSafeAreaPadding()) {
            content(entry)
        }
    }
}

// Пока экран уезжает после popBackStack, он ещё раз рисуется — второй pop снял бы и экран под ним.
@Composable
private fun LeaveIfCurrent(nav: NavHostController, entry: NavBackStackEntry) {
    LaunchedEffect(Unit) {
        if (nav.currentBackStackEntry?.id == entry.id) nav.popBackStack()
    }
}
