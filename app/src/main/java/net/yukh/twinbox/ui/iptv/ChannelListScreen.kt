package net.yukh.twinbox.ui.iptv

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.buttonSurface
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.iptv.isAdult
import net.yukh.twinbox.iptv.isAdultGroup
import net.yukh.twinbox.iptv.hhmm
import net.yukh.twinbox.ui.common.EmptyState
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.OK_HOLD
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.Panel
import net.yukh.twinbox.ui.theme.PanelHi
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

const val ALL_CHANNELS = "Все каналы"
const val FAVORITE_CHANNELS = "★ Избранное"
const val RECENT_CHANNELS = "Недавние"
fun channelGroupLabel(group: String): String = when (group) {
    ALL_CHANNELS -> appText(R.string.all_channels)
    FAVORITE_CHANNELS -> appText(R.string.favorite_group)
    RECENT_CHANNELS -> appText(R.string.recent_group)
    "Без группы" -> appText(R.string.ungrouped)
    else -> group
}

private const val OK_IDLE = 0
private const val OK_DOWN = 1
private const val OK_HELD = 2

fun channelsInGroup(channels: List<TvChannel>, group: String, favorites: List<String>, recent: List<String>): List<TvChannel> =
    when (group) {
        ALL_CHANNELS -> channels.filterNot { it.isAdult() }
        FAVORITE_CHANNELS -> {
            val rank = favorites.withIndex().associate { it.value to it.index }
            channels.filter { it.name in rank && !it.isAdult() }.sortedBy { rank[it.name] }
        }
        RECENT_CHANNELS -> recent.mapNotNull { n -> channels.firstOrNull { it.name == n && !it.isAdult() } }
        else -> channels.filter { it.group == group }
    }

// Preserve usable provider numbers, assigning free numbers to duplicates and plain M3U rows.
internal fun remoteNumbers(channels: List<TvChannel>): IntArray {
    val used = HashSet<Int>()
    val result = IntArray(channels.size)
    channels.forEachIndexed { i, ch ->
        val n = ch.number
        if (!ch.isAdult() && n != null && n in 1..99999 && used.add(n)) result[i] = n
    }
    var next = 1
    for (i in result.indices) if (result[i] == 0 && !channels[i].isAdult()) {
        next = maxOf(i + 1, next)
        while (next in used) next++
        result[i] = next++
    }
    return result
}

private fun searchKey(s: String) = s.trim().lowercase().replace('ё', 'е')

private fun searchChannels(channels: List<TvChannel>, query: String): List<TvChannel> =
    searchKey(query).let { q -> channels.filter { !it.isAdult() && searchKey(it.name).contains(q) } }

/**
 * IPTV: на ТВ — группы слева и каналы справа; на телефоне — чипы групп сверху
 * и список каналов на всю ширину. Текущая передача из EPG — в строке канала.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChannelListScreen(
    repo: AppRepo,
    refreshAll: () -> Unit,
    onPlay: (TvChannel) -> Unit,
) {
    val channels by repo.channels.collectAsStateWithLifecycle()
    val epg by repo.epg.collectAsStateWithLifecycle()
    val sync by repo.sync.collectAsStateWithLifecycle()
    val state by repo.state.collectAsStateWithLifecycle()
    val error = state.playlists.firstOrNull { it.error.isNotBlank() }?.error.orEmpty()
    val scope = rememberCoroutineScope()

    val groups = remember(channels) { listOf(ALL_CHANNELS, FAVORITE_CHANNELS, RECENT_CHANNELS) + net.yukh.twinbox.iptv.M3u.sortedGroups(channels) }
    var group by remember {
        mutableStateOf(state.channelGroup.takeIf { it.isNotBlank() && !it.isAdultGroup() } ?: FAVORITE_CHANNELS)
    }
    val current = group.takeIf { it in groups } ?: ALL_CHANNELS
    var query by rememberSaveable { mutableStateOf("") }
    val searching = query.isNotBlank()
    val visible = remember(channels, current, state.favoriteChannels, state.recentChannels, query) {
        if (searching) searchChannels(channels, query) else channelsInGroup(channels, current, state.favoriteChannels, state.recentChannels)
    }
    val now = remember(epg) { System.currentTimeMillis() }
    fun nowLine(ch: TvChannel): String {
        val p = epg.now(net.yukh.twinbox.iptv.M3u.epgKeys(ch), now) ?: return ""
        return "${p.title} • ${p.start.hhmm()}–${p.stop.hhmm()}"
    }

    val channelFocus = remember { FocusRequester() }
    val groupFocus = remember(groups.size) { List(groups.size) { FocusRequester() } }
    val searchFocus = remember { FocusRequester() }
    val headerFocus = remember { FocusRequester() }
    val listState = rememberSaveable(current, searching, saver = LazyListState.Saver) { LazyListState() }
    val groupState = rememberLazyListState()
    var focusId by rememberSaveable { mutableStateOf(state.lastChannelKey) }
    val focusIndex = visible.indexOfFirst { it.id == focusId }.coerceAtLeast(0)

    suspend fun focusChannels() {
        if (visible.isEmpty()) return
        val index = visible.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
        channelFocus.requestWhenReady()
    }

    // Compose can only find visible rows by geometry. Scroll the requested category
    // into composition first, then let its usual onFocused handler select it.
    suspend fun focusGroupAt(index: Int) {
        if (index == 0 || groupState.layoutInfo.visibleItemsInfo.none { it.index == index }) {
            groupState.scrollToItem(index)
        }
        groupFocus[index].requestWhenReady()
    }

    suspend fun focusGroups() {
        if (searching) searchFocus.requestWhenReady()
        else focusGroupAt(groups.indexOf(current).coerceAtLeast(0))
    }

    // Иначе requestFocus успевает попасть в строку, которой requester принадлежал до перекомпоновки.
    suspend fun afterRecompose() = repeat(2) { withFrameNanos { } }

    LaunchedEffect(channels.isEmpty(), channels.isEmpty() && sync.running, state.playlists.isEmpty()) {
        if (channels.isEmpty() && !sync.running && state.playlists.isEmpty()) {
            headerFocus.requestWhenReady()
            return@LaunchedEffect
        }
        if (visible.isEmpty()) focusGroups() else focusChannels()
    }

    var okState by remember { mutableIntStateOf(OK_IDLE) }

    fun play(ch: TvChannel) {
        focusId = ch.id.takeUnless { ch.isAdult() }
        // из «Недавних» стрелки в плеере листали бы список, который сам переставляется от каждого переключения
        repo.setChannelGroup(if (searching || current == RECENT_CHANNELS) ch.group else current)
        onPlay(ch)
    }

    fun toggleFavorite(ch: TvChannel) {
        if (ch.isAdult() && ch.name !in state.favoriteChannels) return
        if (current != FAVORITE_CHANNELS) {
            repo.toggleFavoriteChannel(ch.name)
            return
        }
        // Фокус уводим до удаления строки: потеряв её, Compose отдаёт фокус первой группе, и та открывается.
        val rest = visible.filter { it.name != ch.name }
        scope.launch {
            if (rest.isEmpty()) {
                focusGroups()
            } else {
                focusId = rest[visible.indexOf(ch).coerceAtMost(rest.size - 1)].id
                afterRecompose()
                focusChannels()
            }
            repo.toggleFavoriteChannel(ch.name)
        }
    }

    val pad = screenContentPad()
    val groupWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.28f).coerceAtMost(300.dp)
    val tv = isTvDevice()
    val numbers = if (tv && !searching && current != RECENT_CHANNELS)
        remember(visible) { remoteNumbers(visible) } else null
    val chipState = rememberLazyListState()
    LaunchedEffect(current, searching, tv) {
        if (tv || searching) return@LaunchedEffect
        val index = groups.indexOf(current).coerceAtLeast(0)
        if (state.reduceMotion) chipState.scrollToItem(index) else chipState.animateScrollToItem(index)
    }

    fun selectGroup(g: String) {
        group = g
        focusId = null
        query = ""
        if (!g.isAdultGroup() && g != state.channelGroup) repo.rememberTvCategory(g)
    }

    fun emptyMessage() = when {
        searching -> appText(R.string.no_results)
        current == FAVORITE_CHANNELS -> appText(R.string.no_favorite_channels)
        current == RECENT_CHANNELS -> appText(R.string.no_recent_channels)
        else -> appText(R.string.no_channels_in_this_group)
    }

    val channelKeyHandler: Modifier.() -> Modifier = {
        if (!tv) this else onPreviewKeyEvent { e ->
            val focused = visible.firstOrNull { it.id == focusId }
            if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                when {
                    e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0 -> okState = OK_DOWN
                    e.type == KeyEventType.KeyDown -> if (okState == OK_DOWN) {
                        okState = OK_HELD
                        focused?.let(::toggleFavorite)
                    }
                    e.type == KeyEventType.KeyUp -> {
                        if (okState == OK_DOWN) focused?.let(::play)
                        okState = OK_IDLE
                    }
                }
                return@onPreviewKeyEvent true
            }
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val at = visible.indexOfFirst { it.id == focusId }
            val wrapTo = when {
                visible.size < 2 || at < 0 -> null
                e.key == Key.DirectionDown && at == visible.lastIndex -> visible.first()
                e.key == Key.DirectionUp && at == 0 -> visible.last()
                else -> null
            }
            if (wrapTo != null) {
                focusId = wrapTo.id
                scope.launch {
                    afterRecompose()
                    focusChannels()
                }
                return@onPreviewKeyEvent true
            }
            when (e.key) {
                Key.DirectionLeft -> { scope.launch { focusGroups() }; true }
                Key.Menu -> { focused?.let(::toggleFavorite); true }
                else -> false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        if (tv) {
            Row(
                Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 24.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("IPTV", fontSize = 30.sp, color = TextMain)
                    Text(
                        when {
                            sync.updatingPlaylists() && channels.isEmpty() -> sync.text.ifBlank { appText(R.string.refreshing_playlist) }
                            else -> buildString {
                                append(appText(R.string.channels_1_s_82, channels.size))
                                when {
                                    sync.updatingPlaylists() -> append(" • ${sync.text}")
                                    sync.failed && sync.text.isNotBlank() && !sync.updatingGuide() -> append(" • ${sync.text}")
                                    epg.channels.isNotEmpty() -> append(appText(R.string.guide_loaded))
                                    state.epgUrl.isNotBlank() -> append(appText(R.string.guide_has_not_been_downloaded_yet))
                                }
                            }
                        },
                        fontSize = 14.sp, color = TextDim,
                    )
                }
                Row(
                    Modifier.onPreviewKeyEvent { e ->
                        if (e.type != KeyEventType.KeyDown || channels.isEmpty()) return@onPreviewKeyEvent false
                        when (e.key) {
                            Key.DirectionDown -> runCatching { searchFocus.requestFocus() }
                            Key.DirectionUp -> scope.launch { focusGroupAt(groups.lastIndex) }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (!state.hideAdultCategories) net.yukh.twinbox.ui.settings.PinControl(repo, header = true)
                    PillButton(appText(R.string.refresh), refreshAll, focusRequester = headerFocus)
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 10.dp)) {
                Text("IPTV", fontSize = 22.sp, color = TextMain)
                Text(
                    when {
                        sync.updatingPlaylists() && channels.isEmpty() -> sync.text.ifBlank { appText(R.string.refreshing_playlist) }
                        else -> buildString {
                            append(appText(R.string.channels_1_s_82, channels.size))
                            when {
                                sync.updatingPlaylists() -> append(" · ${sync.text}")
                                sync.failed && sync.text.isNotBlank() && !sync.updatingGuide() -> append(" · ${sync.text}")
                                epg.channels.isNotEmpty() -> append(" · EPG")
                            }
                            if (!searching && current != ALL_CHANNELS) append(" · ${channelGroupLabel(current)}")
                        }
                    },
                    fontSize = 13.sp, color = TextDim,
                )
                Spacer(Modifier.height(10.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillButton(appText(R.string.refresh), refreshAll)
                    if (!state.hideAdultCategories) net.yukh.twinbox.ui.settings.PinControl(repo, header = true)
                }
            }
        }
        if (error.isNotBlank()) {
            Text(error, fontSize = 14.sp, color = Live, modifier = Modifier.padding(horizontal = pad, vertical = 4.dp))
        }

        if (channels.isEmpty()) {
            val updating = sync.running || state.playlists.isNotEmpty()
            EmptyState(
                title = when {
                    sync.updatingPlaylists() -> sync.text
                    updating -> appText(R.string.refreshing_playlist_140)
                    else -> appText(R.string.no_channels_141)
                },
                hint = if (updating) "" else appText(R.string.add_a_playlist_in_settings),
            )
        } else if (tv) {
            Row(Modifier.weight(1f).fillMaxWidth().padding(horizontal = pad)) {
                Column(
                    Modifier
                        .width(groupWidth)
                        .padding(end = 12.dp)
                        .onPreviewKeyEvent { e ->
                            if (e.key != Key.DirectionRight) return@onPreviewKeyEvent false
                            if (e.type == KeyEventType.KeyDown) scope.launch { focusChannels() }
                            true
                        },
                ) {
                    TvTextField(
                        query,
                        {
                            query = it
                            focusId = null
                        },
                        appText(R.string.search_channels),
                        modifier = Modifier.onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                            when (e.key) {
                                Key.DirectionUp -> runCatching { headerFocus.requestFocus() }
                                Key.DirectionDown -> scope.launch { focusGroupAt(0) }
                                else -> return@onPreviewKeyEvent false
                            }
                            true
                        },
                        placeholder = appText(R.string.name),
                        keyboardType = KeyboardType.Text,
                        focusRequester = searchFocus,
                        onDone = { scope.launch { focusChannels() } },
                    )
                    LazyColumn(
                        Modifier.onPreviewKeyEvent { e ->
                            if (e.type != KeyEventType.KeyDown || e.key != Key.DirectionDown || current != groups.last()) {
                                return@onPreviewKeyEvent false
                            }
                            runCatching { headerFocus.requestFocus() }
                            true
                        },
                        state = groupState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(groups) { index, g ->
                            val count = when (g) {
                                ALL_CHANNELS, FAVORITE_CHANNELS, RECENT_CHANNELS ->
                                    channelsInGroup(channels, g, state.favoriteChannels, state.recentChannels).size
                                else -> channels.count { it.group == g }
                            }
                            GroupRow(
                                channelGroupLabel(g), count, g == current && !searching,
                                focusRequester = groupFocus[index],
                                onFocused = {
                                    if (g != current || searching) {
                                        selectGroup(g)
                                    }
                                },
                            ) { scope.launch { focusChannels() } }
                        }
                    }
                }
                Box(Modifier.width(1.dp).fillMaxSize().background(Color(0xFF1F2732)))
                if (visible.isEmpty()) {
                    Text(emptyMessage(), fontSize = 16.sp, color = TextDim, modifier = Modifier.padding(start = 28.dp, top = 12.dp))
                } else {
                    LazyColumn(
                        Modifier.weight(1f).padding(start = 12.dp).let(channelKeyHandler),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        itemsIndexed(visible, key = { _, c -> c.id }) { index, ch ->
                            ChannelRow(
                                ch, nowLine(ch),
                                rowNumber = numbers?.get(index)?.takeIf { it > 0 },
                                favorite = ch.name in state.favoriteChannels,
                                focusRequester = if (index == focusIndex) channelFocus else null,
                                onFocused = { focusId = ch.id },
                                onLongClick = { toggleFavorite(ch) },
                            ) { play(ch) }
                        }
                    }
                }
            }
        } else {
            Column(Modifier.weight(1f).fillMaxWidth()) {
                TvTextField(
                    query,
                    {
                        query = it
                        focusId = null
                    },
                    appText(R.string.search_channels),
                    modifier = Modifier.padding(horizontal = pad),
                    placeholder = appText(R.string.name),
                    keyboardType = KeyboardType.Text,
                    focusRequester = searchFocus,
                )
                Spacer(Modifier.height(8.dp))
                LazyRow(
                    state = chipState,
                    contentPadding = PaddingValues(horizontal = pad),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    items(groups, key = { it }) { g ->
                        val count = when (g) {
                            ALL_CHANNELS, FAVORITE_CHANNELS, RECENT_CHANNELS ->
                                channelsInGroup(channels, g, state.favoriteChannels, state.recentChannels).size
                            else -> channels.count { it.group == g }
                        }
                        GroupChip(
                            text = channelGroupLabel(g),
                            count = count,
                            selected = g == current && !searching,
                            onClick = { selectGroup(g) },
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                if (visible.isEmpty()) {
                    Text(emptyMessage(), fontSize = 15.sp, color = TextDim, modifier = Modifier.padding(horizontal = pad, vertical = 12.dp))
                } else {
                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = pad),
                        state = listState,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                        contentPadding = PaddingValues(bottom = 24.dp),
                    ) {
                        itemsIndexed(visible, key = { _, c -> c.id }) { index, ch ->
                            ChannelRow(
                                ch, nowLine(ch),
                                rowNumber = numbers?.get(index)?.takeIf { it > 0 },
                                favorite = ch.name in state.favoriteChannels,
                                compact = true,
                                focusRequester = null,
                                onFocused = { focusId = ch.id },
                                onLongClick = { toggleFavorite(ch) },
                            ) { play(ch) }
                        }
                    }
                }
            }
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.watch), OK_HOLD to appText(R.string.favorites_146), "← →" to appText(R.string.groups_channels), "BACK" to appText(R.string.back)))
    }
}

@Composable
private fun GroupChip(text: String, count: Int, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .buttonSurface(selected)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .widthIn(max = 280.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text,
            fontSize = 14.sp,
            color = TextMain,
            modifier = Modifier.widthIn(max = 220.dp),
        )
        Text("$count", fontSize = 12.sp, color = TextDim)
    }
}

@Composable
private fun GroupRow(
    text: String,
    count: Int,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onClick: () -> Unit,
) {
    FocusRow(
        onClick = onClick,
        modifier = Modifier.onFocusChanged { if (it.hasFocus) onFocused() },
        focusRequester = focusRequester,
        background = if (selected) PanelHi else Color.Transparent,
        padding = PaddingValues(horizontal = 14.dp, vertical = 11.dp),
    ) { focused ->
        Text(
            text,
            modifier = Modifier.weight(1f),
            fontSize = 17.sp,
            color = if (selected || focused) Accent else TextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text("$count", fontSize = 13.sp, color = TextDim)
    }
}

@Composable
private fun ChannelRow(
    ch: TvChannel,
    now: String,
    rowNumber: Int?,
    favorite: Boolean,
    compact: Boolean = false,
    focusRequester: FocusRequester?,
    onFocused: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
) {
    val tv = isTvDevice()
    FocusRow(
        onClick = onClick,
        modifier = Modifier.onFocusChanged { if (it.hasFocus) onFocused() },
        focusRequester = focusRequester,
        background = Panel.copy(alpha = if (ch.number != null) 1f else 0.35f),
        onLongClick = onLongClick,
        padding = PaddingValues(horizontal = if (compact) 10.dp else 12.dp, vertical = if (compact) 8.dp else 7.dp),
    ) { focused ->
        if (tv || ch.number != null) {
            Text(
                (rowNumber ?: ch.number)?.toString().orEmpty(),
                modifier = Modifier.width(if (compact) 36.dp else 52.dp),
                fontSize = if (compact) 13.sp else 16.sp,
                color = if (focused) Accent else TextDim,
            )
        }
        Box(
            Modifier
                .size(if (compact) 48.dp else 64.dp, if (compact) 32.dp else 40.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(Color(0xFF0B0E12)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch.logo.isNotBlank()) {
                AsyncImage(ch.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
            } else {
                Text(ch.name.take(2), fontSize = if (compact) 11.sp else 13.sp, color = TextDim)
            }
        }
        Spacer(Modifier.width(if (compact) 10.dp else 14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    ch.name,
                    modifier = Modifier.weight(1f, fill = false),
                    fontSize = if (compact) 15.sp else 18.sp,
                    color = if (focused) Accent else TextMain,
                    maxLines = if (tv) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
                if (favorite) Text("  ★", fontSize = if (compact) 14.sp else 16.sp, color = Accent)
            }
            if (now.isNotBlank()) {
                Text(now, fontSize = if (compact) 12.sp else 13.sp, color = TextDim, maxLines = if (tv) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
