package net.yukh.twinbox

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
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
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.favoriteStartPath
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
import net.yukh.twinbox.ui.settings.AboutScreen
import net.yukh.twinbox.ui.settings.BufferScreen
import net.yukh.twinbox.ui.settings.EpgScreen
import net.yukh.twinbox.ui.settings.LanguageScreen
import net.yukh.twinbox.ui.settings.SettingsScreen
import net.yukh.twinbox.ui.settings.VideoViewModeScreen
import net.yukh.twinbox.ui.smb.AddServerScreen
import net.yukh.twinbox.ui.smb.ServerListScreen
import net.yukh.twinbox.ui.smb.ServerSharesScreen
import net.yukh.twinbox.ui.smb.SmbBrowserScreen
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
        handleView(intent)
        if (!BuildConfig.FDROID) ApkInstaller.handleStatus(this, intent)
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

    override fun onCreate(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            handleView(intent)
        } else {
            incomingLink.value = savedInstanceState.getString("incomingLink")
        }
        super.onCreate(savedInstanceState)
        appResources = resources
        // ответ установщика, если приложение перезапущено им после обновления
        if (!BuildConfig.FDROID) ApkInstaller.handleStatus(this, intent)
        requestedOrientation = if (isTvContext(this)) {
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
        enableEdgeToEdge()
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
            // Уход с экрана на ТВ чаще оставляет процесс живым. Проверяем GitHub
            // каждый раз, когда приложение снова видно, а не только при холодном старте.
            if (!BuildConfig.FDROID) LaunchedEffect(lifecycle) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                    if (!repo.state.value.autoUpdate) return@repeatOnLifecycle
                    updater.markChecked()
                    val available = updater.check() is UpdateChecker.Result.Available
                    hasUpdate = available
                    if (available) openUpdate = true
                }
            }
            TwinboxTheme {
                Box {
                    AppNavHost(
                        repo, proxy, updater,
                        updateAvailable = hasUpdate,
                        openUpdate = openUpdate,
                        onOpenUpdate = { openUpdate = true },
                        onUpdateOpened = { openUpdate = false },
                    )
                }
            }
        }
    }
}

object Routes {
    const val HOME = "home"
    const val TV = "tv"
    const val GUIDE = "guide"
    const val SMB = "smb"
    const val DLNA = "dlna"
    const val OPEN_LINK = "open-link"
    const val NETWORK_PLAYER = "network-player"
    const val SETTINGS = "settings"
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
    fun channel(channelId: String) = "player/" + pack("ch", channelId)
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
) {
    val nav = rememberNavController()
    val dlnaBrowser = remember { DlnaBrowserState() }
    var networkMedia by remember { mutableStateOf<NetworkMedia?>(null) }
    fun playNetworkMedia(media: NetworkMedia) {
        networkMedia = media
        nav.navigate(Routes.NETWORK_PLAYER)
    }
    val scope = rememberCoroutineScope()
    val activity = LocalContext.current as? MainActivity
    val incomingLink = activity?.incomingLink?.value
    val refreshAll: () -> Unit = {
        if (!repo.sync.value.running) {
            repo.notePlaylistSync()
            scope.launch(Dispatchers.IO) { runCatching { repo.sync(force = true) } }
        }
    }
    LaunchedEffect(openUpdate) {
        if (BuildConfig.FDROID || !openUpdate) return@LaunchedEffect
        nav.navigate(Routes.UPDATE) { launchSingleTop = true }
        onUpdateOpened()
    }
    NavHost(nav, startDestination = Routes.HOME) {
        menuDestination(Routes.HOME) {
            HomeScreen(
                repo,
                onTv = { nav.navigate(Routes.TV) },
                onGuide = { nav.navigate(Routes.GUIDE) },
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
                updateAvailable = updateAvailable,
                onOpenUpdate = onOpenUpdate,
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
            GuideScreen(repo) { channel ->
                repo.rememberPosition(channel.id, null, "")
                nav.navigate(Routes.channel(channel.id))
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
                when {
                    favoriteRoot != null -> state.favoriteStartPath(shareId, favoriteRoot)
                    state.lastShareId == shareId -> state.lastPath
                    else -> ""
                }
            }
            SmbBrowserScreen(
                repo, shareId, startPath, favoriteRoot,
                onPlay = { path -> nav.navigate(Routes.file(shareId, path)) },
                onBack = { nav.popBackStack() },
            )
        }
        menuDestination(Routes.SETTINGS) {
            SettingsScreen(repo, nav, refreshAll)
        }
        menuDestination(Routes.LANGUAGE) {
            LanguageScreen(
                language = AppLanguage.current(LocalContext.current),
                onSelect = { activity?.selectLanguage(it) },
            )
        }
        menuDestination(Routes.ABOUT) {
            AboutScreen(repo, updater) { nav.navigate(Routes.UPDATE) }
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
        if (!BuildConfig.FDROID) menuDestination(Routes.UPDATE) {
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
        menuDestination(Routes.OPEN_LINK) {
            OpenLinkScreen(onPlay = ::playNetworkMedia, onBack = { nav.popBackStack() })
        }
        menuDestination(Routes.DLNA) {
            DlnaBrowserScreen(dlnaBrowser, onPlay = ::playNetworkMedia)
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
