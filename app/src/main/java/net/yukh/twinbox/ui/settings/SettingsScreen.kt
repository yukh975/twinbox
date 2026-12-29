package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.R
import net.yukh.twinbox.ui.photos.PhotoRequest
import net.yukh.twinbox.ui.photos.PhotoSettingsScreen
import net.yukh.twinbox.ui.common.SectionCard
import net.yukh.twinbox.ui.common.SectionGrid
import net.yukh.twinbox.data.watchedThreshold
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector
import net.yukh.twinbox.appText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import net.yukh.twinbox.ui.common.requestWhenReady
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay
import net.yukh.twinbox.AppLanguage
import net.yukh.twinbox.Routes
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.SettingsGroup
import net.yukh.twinbox.data.StorageItem
import net.yukh.twinbox.data.FileBehavior
import net.yukh.twinbox.data.SubtitleColor
import net.yukh.twinbox.data.visibleStart
import net.yukh.twinbox.data.OSD_SECONDS
import net.yukh.twinbox.data.SUBTITLE_SIZES
import net.yukh.twinbox.data.GUIDE_OFFSETS
import net.yukh.twinbox.data.GUIDE_PERIODS
import net.yukh.twinbox.data.PLAYLIST_PERIODS
import net.yukh.twinbox.data.RECONNECT_OPTIONS
import net.yukh.twinbox.data.HomeSection
import net.yukh.twinbox.data.defaultCards
import net.yukh.twinbox.data.frameFolder
import net.yukh.twinbox.data.orderedCards
import net.yukh.twinbox.data.orderedShelves
import net.yukh.twinbox.ui.common.PillButton
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.data.iptvBufferSeconds
import net.yukh.twinbox.data.favoriteFolders
import net.yukh.twinbox.data.smbCounts
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain
import java.text.SimpleDateFormat
import java.util.Locale

internal enum class SettingsPage(
    val route: String, val title: Int, val hint: Int, val icon: ImageVector, val first: String,
    val shortHint: Int, val shortTitle: Int = title,
) {
    GENERAL("settings/general", R.string.general, R.string.general_hint, Icons.Filled.Tune,
        Routes.LANGUAGE, R.string.short_home),
    TV("settings/television", R.string.television, R.string.television_hint, Icons.Filled.LiveTv,
        Routes.ADD_PLAYLIST, R.string.short_tv_hint, R.string.short_tv),
    FILES("settings/files", R.string.smb_shares, R.string.network_hint, Icons.Filled.Storage,
        Routes.SMB, R.string.short_network_hint, R.string.short_files),
    PLAYER("settings/player", R.string.player, R.string.player_hint, Icons.Filled.Movie,
        Routes.APPEARANCE, R.string.short_player_hint, R.string.short_player),
    PHOTOS(Routes.PHOTO_SETTINGS, R.string.ph_settings, R.string.photos_hint, Icons.Filled.PhotoLibrary,
        Routes.PHOTO_SETTINGS, R.string.short_photos_hint, R.string.short_photos),
    DATA("settings/data", R.string.data, R.string.data_hint, Icons.Filled.Save,
        Routes.STORAGE, R.string.short_data_hint),
}

@Composable
internal fun SettingsScreen(nav: NavHostController) {
    ScreenScaffold(appText(R.string.settings), showBack = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(screenContentPad())) {
            SectionGrid(SettingsPage.entries.map { page ->
                SectionCard(page.route, page.icon, appText(page.title), appText(page.hint),
                    appText(page.shortTitle), appText(page.shortHint)) { nav.navigate(page.route) }
            })
        }
    }
}

internal fun watchedLabel(seconds: Int) = when (seconds) {
    0 -> appText(R.string.watched_disabled)
    60 -> appText(R.string.watched_min)
    120, 180 -> appText(R.string.watched_mins, seconds / 60)
    300 -> appText(R.string.watched_five)
    else -> appText(R.string.watched_sec, seconds)
}

@Composable
internal fun SettingsDetail(
    page: SettingsPage, repo: AppRepo, nav: NavHostController,
    openPhotos: (PhotoRequest) -> Unit, refreshAll: () -> Unit,
) {
    if (page == SettingsPage.PHOTOS) {
        PhotoSettingsScreen(repo, openPhotos)
        return
    }
    var diagnostics by remember { mutableStateOf(false) }
    if (diagnostics) Diagnostics(repo.errors) { diagnostics = false }
    var manageChannels by remember { mutableStateOf(false) }
    if (manageChannels) ChannelVisibility(repo) { manageChannels = false }
    val language = AppLanguage.current(LocalContext.current)
    val state by repo.state.collectAsStateWithLifecycle()
    val sync by repo.sync.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    val focus = remember { FocusRequester() }
    val ambient = net.yukh.twinbox.ui.common.LocalAmbient.current
    val tv = net.yukh.twinbox.ui.common.isTvDevice()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var returnRoute by rememberSaveable(page) { mutableStateOf(page.first) }
    var indexWithoutPlaylists by rememberSaveable { mutableStateOf(0) }
    var armed by remember { mutableStateOf<String?>(null) }
    val loadedAt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    // Restore after the child has released focus, including a quick Back during animation.
    LaunchedEffect(lifecycle) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (ambient != null && (ambient.sleeping || ambient.restoring)) return@repeatOnLifecycle
            val route = returnRoute
            if (list.layoutInfo.visibleItemsInfo.none { it.key == route }) {
                val count = if (page == SettingsPage.TV) repo.state.value.playlists.size else 0
                list.scrollToItem((indexWithoutPlaylists + count).coerceAtLeast(0))
            }
            focus.requestWhenReady()
        }
    }

    fun LazyListScope.destination(route: String, title: Int, subtitle: String = "") {
        item(key = route) {
            SettingsRow(appText(title), subtitle, focusRequester = focus.takeIf { route == returnRoute }) {
                val row = list.layoutInfo.visibleItemsInfo.firstOrNull { it.key == route }
                val count = if (page == SettingsPage.TV) state.playlists.size else 0
                indexWithoutPlaylists = (row?.index ?: 0) - count
                returnRoute = route
                nav.navigate(route)
            }
        }
    }
    LaunchedEffect(armed) {
        if (armed != null) {
            delay(4_000)
            armed = null
        }
    }

    ScreenScaffold(appText(page.title), showBack = true) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = list,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            when (page) {
                SettingsPage.GENERAL -> {
                    destination(Routes.LANGUAGE, R.string.app_language, appText(language.labelRes))
                    destination(Routes.START_SECTION, R.string.startup_section, startLabel(state.visibleStart()))
                    item { SettingsRow(appText(R.string.exit_confirm), checked = state.confirmExit) { repo.setConfirmExit(!state.confirmExit) } }
                    if (tv) item(key = "navigationSounds") {
                        SettingsRow(appText(R.string.navigation_sounds), checked = state.navigationSounds) {
                            repo.setNavigationSounds(!state.navigationSounds)
                        }
                    }
                    item { SettingsRow(appText(R.string.diag_page)) { diagnostics = true } }
                    destination(Routes.HOME_SECTIONS, R.string.home_sections)
                    item { GroupReset(repo, SettingsGroup.HOME, appText(R.string.home_title)) }
                }
                SettingsPage.TV -> {
                    items(state.playlists, key = { "playlist:${it.id}" }) { pl ->
                        val confirm = armed == pl.id
                        SettingsRow(
                            title = pl.name,
                            subtitle = when {
                                confirm -> appText(R.string.press_ok_again_to_delete_the)
                                pl.error.isNotBlank() -> pl.error
                                else -> appText(R.string.channels_1_s, pl.channelCount) + if (pl.loadedAt > 0) " · " + loadedAt.format(pl.loadedAt) else ""
                            },
                            trailing = appText(R.string.delete_46),
                            error = confirm || pl.error.isNotBlank(),
                        ) {
                            if (confirm) {
                                armed = null
                                repo.removePlaylist(pl.id)
                            } else {
                                armed = pl.id
                            }
                        }
                    }
                    destination(Routes.ADD_PLAYLIST, R.string.add_playlist)
                    item {
                        SettingsRow(
                            appText(R.string.refresh_playlists_and_guide),
                            when {
                                sync.running -> sync.text
                                sync.text.isNotBlank() -> sync.text
                                else -> appText(R.string.download_playlists_and_guide_again)
                            },
                            error = sync.failed,
                            busy = sync.running,
                            onClick = refreshAll,
                        )
                    }
                    destination(Routes.EPG, R.string.program_guide, state.epgUrl.ifBlank { appText(R.string.from_the_playlists_x_tvg_url) })

                    destination(Routes.IPTV_BUFFER, R.string.iptv_buffer, appText(R.string.label_1_s_s, state.iptvBufferSeconds()))

                    item {
                        SettingsRow(
                            appText(R.string.hide_adult_categories),
                            checked = state.hideAdultCategories,
                        ) { repo.setHideAdultCategories(!state.hideAdultCategories) }
                    }

                    item {
                        SettingsRow(appText(R.string.auto_play_last), checked = state.autoPlayLast) {
                            repo.setAutoPlayLast(!state.autoPlayLast)
                        }
                    }
                    item { PinControl(repo) }
                    if (state.favoriteChannels.size > 1) destination(Routes.FAVORITE_ORDER, R.string.favorite_order)
                    item { SettingsRow(appText(R.string.visible_channels)) { manageChannels = true } }
                    destination(Routes.IPTV_OPTIONS, R.string.iptv_options)
                    item { GroupReset(repo, SettingsGroup.IPTV, appText(page.title)) }
                }
                SettingsPage.FILES -> {
                    destination(Routes.SMB, R.string.network, smbCounts(state.servers.size, state.favoriteFolders().count { !it.first.local }))
                    destination(Routes.ADD_SERVER, R.string.add_server)

                    destination(Routes.SMB_SORT, R.string.smb_sort, sortLabel(state.smbOrder))
                    destination(Routes.FILE_BEHAVIOR, R.string.file_behavior, behaviorLabel(state.fileBehavior))
                    item { GroupReset(repo, SettingsGroup.SMB, appText(R.string.smb_shares)) }
                }
                SettingsPage.PLAYER -> {
                    destination(Routes.APPEARANCE, R.string.player_appearance)
                    destination(Routes.AUDIO_LANGUAGE, R.string.preferred_audio, audioLabel(state.preferredAudio))
                    destination(Routes.AUDIO_DELAY, R.string.sync_audio, audioDelayLabel(state.audioDelayMs))
                    item { OptionRow(appText(R.string.speed_file), state.speedPercent, (50..200 step 25).toList(),
                        { (it / 100f).toString() + "×" }, repo::speed) }
                    item { OptionRow(appText(R.string.sub_shift), state.subtitleDelayMs, (-5000..5000 step 100).toList(),
                        { appText(R.string.millis_value, it) }, repo::subtitleDelay) }
                    item { OptionRow(appText(R.string.seek_short), state.seekStep, listOf(5, 10, 15, 30, 60),
                        { appText(R.string.seek_seconds_value, it) }, repo::seekStep) }
                    item { OptionRow(appText(R.string.seek_long), state.bigSeekMinutes, listOf(1, 2, 5, 10, 15),
                        { appText(R.string.timer_minutes, it) }, repo::bigStep) }
                    item {
                        SettingsRow(appText(R.string.stream_info), checked = state.showStreamInfo) {
                            repo.setStreamInfo(!state.showStreamInfo)
                        }
                    }
                    destination(Routes.VIDEO_VIEW_MODE, R.string.video_view_mode, videoViewModeLabel(state.videoViewMode))
                    item {
                        SettingsRow(
                            appText(R.string.when_a_file_ends),
                            if (state.autoNext) appText(R.string.play_the_next_file_in_the) else appText(R.string.return_to_the_file_list),
                        ) { repo.setAutoNext(!state.autoNext) }
                    }
                    destination(Routes.WATCHED_THRESHOLD, R.string.watched_threshold,
                        watchedLabel(state.watchedThreshold()) + " · " + appText(R.string.watched_help))
                    destination(Routes.SMB_BUFFER, R.string.smb_file_buffer, appText(R.string.label_1_s_s, state.bufferSec))

                    item { GroupReset(repo, SettingsGroup.PLAYER, appText(R.string.player)) }
                }
                SettingsPage.DATA -> {
                    destination(Routes.STORAGE, R.string.storage_title)
                    destination(Routes.BACKUP, R.string.backup, appText(R.string.cloud_backup_code_or_file))
                    // This section has actions only. The reset must never delete user data.
                    item { ResetControl(appText(R.string.data), false) { false } }
                }
                SettingsPage.PHOTOS -> Unit // Own scaffold above
            }
        }
    }
}

@Composable
internal fun BufferScreen(
    title: String,
    current: Int,
    options: List<Int>,
    description: String? = null,
    onSelect: (Int) -> Unit,
) {
    // Older settings or restored backups can contain a valid value outside the presets.
    val choices = if (current in 1..60 && current !in options) (options + current).sorted() else options
    val focusedValue = choices.minBy { kotlin.math.abs(it.toLong() - current) }
    val selectedFocus = remember { FocusRequester() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (choices.indexOf(focusedValue) - 2).coerceAtLeast(0),
    )
    AutoFocus(selectedFocus)
    ScreenScaffold(title, showBack = true) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            if (description != null) {
                item { SectionTitle(description) }
            }
            items(choices) { seconds ->
                SettingsRow(
                    title = appText(R.string.label_1_s_s, seconds),
                    trailing = if (seconds == current) appText(R.string.selected_option) else "",
                    focusRequester = if (seconds == focusedValue) selectedFocus else null,
                ) { onSelect(seconds) }
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, fontSize = 13.sp, color = TextDim, modifier = Modifier.padding(top = 10.dp))
}

@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String = "",
    trailing: String = "",
    error: Boolean = false,
    busy: Boolean = false,
    focusRequester: FocusRequester? = null,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val modifier = if (checked == null) Modifier else Modifier.semantics {
        role = Role.Checkbox
        toggleableState = ToggleableState(checked)
    }
    FocusRow(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
        padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
    ) { focused ->
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 17.sp,
                color = if (focused) Accent else TextMain,
                softWrap = true,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    softWrap = true,
                    color = when {
                        error -> Live
                        busy -> Accent
                        else -> TextDim
                    },
                )
            }
        }
        if (trailing.isNotBlank()) Text(trailing, fontSize = 13.sp, color = TextDim)
        if (checked != null) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.padding(start = 12.dp),
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = TextDim, checkmarkColor = Bg),
            )
        }
    }
}

internal fun sortLabel(order: SmbOrder) = appText(when (order) {
    SmbOrder.NAME -> R.string.sort_name
    SmbOrder.DATE -> R.string.sort_date
    SmbOrder.SIZE -> R.string.sort_size
    SmbOrder.DATE_ASC -> R.string.sort_modified_asc
    SmbOrder.TAKEN -> R.string.sort_taken
})

internal fun audioDelayLabel(ms: Int) = when {
    ms == 0 -> appText(R.string.sync_default)
    else -> appText(if (ms < 0) R.string.sync_early else R.string.sync_late, kotlin.math.abs(ms))
}

internal fun audioLabel(code: String): String = if (code.isBlank()) appText(R.string.player_auto)
    else Locale.forLanguageTag(code).let { it.getDisplayLanguage(it) }

@Composable
internal fun <T> ChoiceScreen(title: String, choices: List<T>, current: T, label: (T) -> String, showSelection: Boolean = true, actions: (@Composable () -> Unit)? = null, select: (T) -> Unit) {
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    ScreenScaffold(title, actions = actions ?: {}, showBack = actions == null) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = rememberLazyListState((choices.indexOf(current) - 1).coerceAtLeast(0))) {
            items(choices) { option ->
                SettingsRow(label(option), trailing = if (showSelection && option == current) appText(R.string.selected_option) else "",
                    focusRequester = focus.takeIf { option == current }) { select(option) }
            }
        }
    }
}

@Composable
internal fun FavoriteOrderScreen(repo: AppRepo) {
    val state by repo.state.collectAsStateWithLifecycle()
    val names = remember(state.favoriteChannels) { state.favoriteChannels.distinct() }
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    ScreenScaffold(appText(R.string.favorite_order), showBack = true) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
            items(names.size, key = { names[it] }) { index ->
                val name = names[index]
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("${index + 1}. $name", color = TextMain, modifier = Modifier.weight(1f))
                    MoveButtons(name, index, names.size, focus.takeIf { index == 0 }) { repo.moveFavorite(name, it) }
                }
            }
        }
    }
}

@Composable
private fun MoveButtons(label: String, index: Int, count: Int, first: FocusRequester? = null, move: (Int) -> Unit) {
    for (delta in listOf(-1, 1)) {
        val description = appText(if (delta < 0) R.string.move_earlier else R.string.move_later, label)
        PillButton(if (delta < 0) "↑" else "↓", { move(delta) },
            modifier = Modifier.semantics { contentDescription = description },
            focusRequester = first.takeIf { delta == 1 },
            enabled = index + delta in 0 until count)
    }
}

@Composable
internal fun HomeSectionsScreen(repo: AppRepo) {
    val state by repo.state.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    val tv = net.yukh.twinbox.ui.common.isTvDevice()
    ScreenScaffold(appText(R.string.home_sections), showBack = true) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
            item {
                SettingsRow(appText(R.string.reduce_motion), checked = state.reduceMotion, focusRequester = focus) {
                    repo.reduceMotion(!state.reduceMotion)
                }
            }
            item { OptionRow(appText(R.string.continue_count), state.continueCount,
                listOf(1, 3, 5, 10), { it.toString() }, repo::continueCount) }
            item { OptionRow(appText(R.string.card_size), state.cardSize, listOf(80, 100, 125),
                { appText(when (it) { 80 -> R.string.small_card; 125 -> R.string.large_card; else -> R.string.regular_card }) },
                repo::cardSize) }
            item { SettingsRow(appText(R.string.card_captions), checked = state.cardCaptions) { repo.captions(!state.cardCaptions) } }
            item { OptionRow(appText(R.string.ui_scale), state.interfaceScale, listOf(85, 100, 115, 130),
                { "$it%" }, repo::interfaceScale) }
            if (tv) item {
                SettingsRow(appText(R.string.home_clock), checked = state.showClock) { repo.showClock(!state.showClock) }
            }
            val cards = defaultCards.orderedCards(state.homeOrder) { it }
            items(cards, key = { it }) { id ->
                val section = when (id) {
                    "tv" -> HomeSection.IPTV
                    "guide" -> HomeSection.GUIDE
                    "files" -> HomeSection.SMB
                    "device" -> HomeSection.DEVICE
                    "frame" -> HomeSection.FRAME
                    "dlna" -> HomeSection.DLNA
                    "link" -> HomeSection.LINK
                    else -> null
                }
                val label = when (id) {
                    "settings" -> appText(R.string.settings)
                    "about" -> appText(R.string.about_app_title)
                    else -> startLabel(section)
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        if (section == null) Text(label, color = TextMain, modifier = Modifier.padding(18.dp))
                        else {
                            val hint = if (section == HomeSection.FRAME && state.frameFolder() == null)
                                appText(R.string.ph_settings) + " → " + appText(R.string.ph_frame_folder)
                            else ""
                            SettingsRow(label, hint, checked = section !in state.hiddenSections) { repo.toggleSection(section) }
                        }
                    }
                    MoveButtons(label, cards.indexOf(id), cards.size) { repo.moveCard(id, it) }
                }
            }
            val shelves = state.orderedShelves()
            item { Text(appText(R.string.home_shelves), color = TextDim, modifier = Modifier.padding(18.dp)) }
            items(shelves, key = { it.name }) { section ->
                val label = startLabel(section)
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Column(Modifier.weight(1f)) {
                        SettingsRow(label, checked = section !in state.hiddenSections) { repo.toggleSection(section) }
                    }
                    MoveButtons(label, shelves.indexOf(section), shelves.size) { repo.moveShelf(section, it) }
                }
            }
            item { GroupReset(repo, SettingsGroup.SECTIONS, appText(R.string.home_sections)) }
        }
    }
}

@Composable
internal fun StorageScreen(repo: AppRepo) {
    val context = LocalContext.current
    val focus = remember { FocusRequester() }
    var armed by remember { mutableStateOf<StorageItem?>(null) }
    var pending by remember { mutableStateOf<StorageItem?>(null) }
    var usage by remember { mutableStateOf<Pair<Long, Map<StorageItem, Long>>?>(null) }
    var message by remember { mutableStateOf("") }
    AutoFocus(focus)
    LaunchedEffect(armed) {
        if (armed != null) {
            delay(4_000)
            armed = null
        }
    }
    val history by repo.state.collectAsStateWithLifecycle()
    LaunchedEffect(history.recentChannels.size, history.resume.size, history.watched.size) {
        if (usage != null && pending == null) {
            usage = repo.storageUsage()
            message = ""
        }
    }
    LaunchedEffect(pending) {
        val target = pending
        if (target == null && usage != null) return@LaunchedEffect
        try {
            if (target != null) repo.clearStorage(target)
            usage = repo.storageUsage()
            if (target != null) message = appText(R.string.clear_ok)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            message = appText(R.string.storage_error)
        } finally {
            pending = null
        }
    }
    ScreenScaffold(appText(R.string.storage_title), showBack = true) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
            item {
                val free = usage?.let { android.text.format.Formatter.formatFileSize(context, it.first) } ?: "…"
                SectionTitle(listOf(appText(R.string.free_space), free, message).filter { it.isNotBlank() }.joinToString(" · "))
            }
            items(StorageItem.entries) { item ->
                val label = when (item) {
                    StorageItem.GUIDE -> R.string.guide_cache
                    StorageItem.LOGOS -> R.string.logos_cache
                    StorageItem.SMB -> R.string.metadata_cache
                    StorageItem.THUMBNAILS -> R.string.thumbnail_usage
                    StorageItem.PREVIEW -> R.string.resume_usage
                    StorageItem.CHANNEL_HISTORY -> R.string.clear_tv
                    StorageItem.FILE_HISTORY -> R.string.clear_smb
                }
                val amount = usage?.second?.get(item)
                val confirm = armed == item
                val history = item == StorageItem.CHANNEL_HISTORY || item == StorageItem.FILE_HISTORY
                SettingsRow(appText(label), when {
                    confirm -> appText(R.string.clear_again)
                    amount == null -> "…"
                    history -> amount.toString()
                    else -> android.text.format.Formatter.formatFileSize(context, amount)
                }, trailing = if (history) "" else appText(R.string.clear_action),
                    error = confirm, busy = pending == item, focusRequester = focus.takeIf { item == StorageItem.GUIDE }) {
                    if (pending == null) {
                        message = ""
                        armed = if (confirm) null else item
                        if (confirm) pending = item
                    }
                }
            }
        }
    }
}

internal class NumberOption(
    val title: Int, val choices: List<Int>, val current: Int,
    val label: (Int) -> String, val select: (Int) -> Unit,
)

@Composable
internal fun NumberSettings(repo: AppRepo, group: SettingsGroup, title: Int, options: List<NumberOption>) {
    var selected by rememberSaveable { mutableStateOf<Int?>(null) }
    var last by rememberSaveable { mutableStateOf(options.first().title) }
    val current = options.firstOrNull { it.title == selected }
    if (current != null) {
        androidx.activity.compose.BackHandler { selected = null }
        ChoiceScreen(appText(current.title), current.choices, current.current, current.label) {
            current.select(it)
            selected = null
        }
        return
    }
    val focus = remember { FocusRequester() }
    val list = rememberLazyListState()
    net.yukh.twinbox.ui.common.RestoreListFocus(list, options.indexOfFirst { it.title == last }, focus)
    ScreenScaffold(appText(title), showBack = true) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad()), state = list) {
            items(options, key = { it.title }) { option ->
                SettingsRow(appText(option.title), option.label(option.current),
                    focusRequester = focus.takeIf { option.title == last }) {
                    last = option.title
                    selected = option.title
                }
            }
            item { GroupReset(repo, group, appText(title)) }
        }
    }
}

@Composable
internal fun IptvOptions(repo: AppRepo) {
    val state by repo.state.collectAsStateWithLifecycle()
    val hours = { h: Int -> appText(R.string.period_hours, h) }
    NumberSettings(repo, SettingsGroup.IPTV_OPTIONS, R.string.iptv_options, listOf(
        NumberOption(R.string.reconnect_count, RECONNECT_OPTIONS, state.reconnectAttempts,
            { if (it == 0) appText(R.string.off) else it.toString() }, repo::setReconnectAttempts),
        NumberOption(R.string.playlist_period, PLAYLIST_PERIODS, state.playlistHours, hours, repo::setPlaylistHours),
        NumberOption(R.string.guide_period, GUIDE_PERIODS, state.guideHours, hours, repo::setGuideHours),
        NumberOption(R.string.guide_offset, GUIDE_OFFSETS, state.guideOffsetMinutes, { minutes ->
            val abs = kotlin.math.abs(minutes)
            if (minutes == 0) appText(R.string.off)
            else (if (minutes < 0) "−" else "+") + "%02d:%02d".format(Locale.ROOT, abs / 60, abs % 60)
        }, repo::setGuideOffset),
    ))
}

internal fun startLabel(section: HomeSection?) = when (section) {
    HomeSection.IPTV -> appText(R.string.television)
    HomeSection.GUIDE -> appText(R.string.tv_guide)
    HomeSection.DEVICE -> appText(R.string.device_media)
    HomeSection.FRAME -> appText(R.string.ph_home_frame)
    HomeSection.SMB -> appText(R.string.smb_shares)
    HomeSection.DLNA -> "DLNA / UPnP"
    HomeSection.LINK -> appText(R.string.open_network_link)
    HomeSection.FOLDERS -> appText(R.string.folder_shelf)
    HomeSection.FAVORITES -> appText(R.string.favorite_channels)
    HomeSection.RECENT -> appText(R.string.recently_watched_channels)
    HomeSection.CONTINUE -> appText(R.string.continue_watching)
    null -> appText(R.string.home_title)
}

internal fun behaviorLabel(value: FileBehavior) = appText(when (value) {
    FileBehavior.ASK -> R.string.ask_each_time
    FileBehavior.RESUME -> R.string.resume_file
    FileBehavior.RESTART -> R.string.play_from_beginning
})

@Composable
internal fun AppearanceScreen(repo: AppRepo) {
    val state by repo.state.collectAsStateWithLifecycle()
    NumberSettings(repo, SettingsGroup.APPEARANCE, R.string.player_appearance, listOf(
        NumberOption(R.string.hide_controls, OSD_SECONDS, state.osdSeconds,
            { appText(R.string.label_1_s_s, it) }, repo::setOsdSeconds),
        NumberOption(R.string.sub_scale, SUBTITLE_SIZES, state.subtitlePercent,
            { "$it%" }, repo::setSubtitlePercent),
        NumberOption(R.string.sub_color, SubtitleColor.entries.indices.toList(), state.subtitleColor.ordinal,
            { appText(when (SubtitleColor.entries[it]) {
                SubtitleColor.AUTO -> R.string.player_auto
                SubtitleColor.WHITE -> R.string.sub_white
                SubtitleColor.YELLOW -> R.string.sub_yellow
                SubtitleColor.CYAN -> R.string.sub_cyan
            }) }, { repo.setSubtitleColor(SubtitleColor.entries[it]) }),
    ))
}
