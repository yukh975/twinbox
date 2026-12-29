package net.yukh.twinbox.ui.iptv
import net.yukh.twinbox.iptv.archive
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.common.TvTextField
import androidx.compose.ui.window.Dialog
import androidx.compose.foundation.lazy.items
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers


import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.buttonSurface
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.contentDescription
import net.yukh.twinbox.iptv.Reminders
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import kotlinx.coroutines.delay
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.Epg
import net.yukh.twinbox.iptv.M3u
import net.yukh.twinbox.iptv.Program
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.iptv.isAdult
import net.yukh.twinbox.iptv.hhmm
import net.yukh.twinbox.ui.common.EmptyState
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.common.tvClickable
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Panel
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain
import java.util.Calendar

private const val HALF_HOUR = 30 * 60_000L

/**
 * Таблица передач, как сетка в Kodi и OTT: слева каналы, сверху время,
 * передачи стоят по часам в строке канала. Описание передачу не раздувает.
 * Группа списка в IPTV этим экраном не меняется.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GuideScreen(repo: AppRepo, onArchive: (NetworkMedia) -> Unit, onPlay: (TvChannel) -> Unit) {
    val channels by repo.channels.collectAsStateWithLifecycle()
    val epg by repo.epg.collectAsStateWithLifecycle()
    val sync by repo.sync.collectAsStateWithLifecycle()
    val state by repo.state.collectAsStateWithLifecycle()
    val tv = isTvDevice()
    val pad = screenContentPad()
    val width = LocalConfiguration.current.screenWidthDp.dp
    val nameWidth = if (tv) (width * 0.25f).coerceAtMost(232.dp) else 120.dp
    val spanMs = if (tv && width >= 720.dp) 150 * 60_000L else 90 * 60_000L
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = System.currentTimeMillis()
        }
    }
    var favoritesOnly by rememberSaveable { mutableStateOf(false) }
    var focusId by rememberSaveable { mutableStateOf<String?>(null) }
    var origin by rememberSaveable { mutableLongStateOf(alignHalfHour(System.currentTimeMillis()) - HALF_HOUR) }
    var cursor by rememberSaveable { mutableLongStateOf(System.currentTimeMillis()) }
    var inFilter by remember { mutableStateOf(false) }
    val visible = remember(channels, favoritesOnly, state.favoriteChannels) {
        val favoriteNames = state.favoriteChannels.toSet()
        val favorites = channelsInGroup(channels, FAVORITE_CHANNELS, state.favoriteChannels, emptyList())
        val others = channels.filterNot { it.isAdult() || it.name in favoriteNames }
        if (favoritesOnly) favorites else favorites + others
    }
    LaunchedEffect(visible) {
        if (visible.isEmpty()) {
            if (favoritesOnly || channels.isNotEmpty()) inFilter = true
            return@LaunchedEffect
        }
        if (visible.none { it.id == focusId }) focusId = visible.first().id
    }
    val focused = visible.firstOrNull { it.id == focusId }
    val focusedSchedule = focused?.let { epg.schedule(M3u.epgKeys(it)) }.orEmpty()
    val program = focusedSchedule.at(cursor)
    val cellFocus = remember { FocusRequester() }
    val filterFocus = remember { FocusRequester() }
    val searchFocus = remember { FocusRequester() }
    var searchTab by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }

    val listState = rememberLazyListState()

    fun show(at: Long) {
        cursor = at
        if (at < origin || at >= origin + spanMs - 15 * 60_000L) {
            origin = alignHalfHour(at) - HALF_HOUR
        }
    }

    LaunchedEffect(focusId, cursor, inFilter, visible, searchTab, searching) {
        if (searching) return@LaunchedEffect
        if (inFilter && searchTab) {
            searchFocus.requestWhenReady()
            return@LaunchedEffect
        }
        if (inFilter) {
            filterFocus.requestWhenReady()
            return@LaunchedEffect
        }
        if (visible.isEmpty()) return@LaunchedEffect
        val index = visible.indexOfFirst { it.id == focusId }.coerceAtLeast(0)
        if (listState.layoutInfo.visibleItemsInfo.none { it.index == index }) listState.scrollToItem(index)
        cellFocus.requestWhenReady()
    }

    var upcoming by remember { mutableStateOf<Pair<TvChannel, Program>?>(null) }
    upcoming?.let { (ch, row) ->
        net.yukh.twinbox.iptv.ReminderDialog(
            Reminders.find(ch, row) ?: net.yukh.twinbox.iptv.Reminder(ch, row),
            { upcoming = null }, { onPlay(ch) })
    }
    val reminderAction = when {
        program == null || focused == null || program.start <= now -> null
        Reminders.find(focused, program) != null -> R.string.epg_reminder
        else -> R.string.epg_remind
    }
    fun playFocused() {
        val ch = focused ?: return
        if (program != null && program.start > System.currentTimeMillis()) {
            upcoming = ch to program
            return
        }
        val url = ch.archive(program, System.currentTimeMillis())
        if (url != null && program != null) onArchive(NetworkMedia(url, program.title)) else onPlay(ch)
    }

    if (searching) Dialog(onDismissRequest = { searching = false }) {
        var query by remember { mutableStateOf("") }
        var matches by remember { mutableStateOf<List<Pair<TvChannel, Program>>?>(null) }
        LaunchedEffect(query, epg, channels) {
            matches = null
            val text = query.trim()
            if (text.isEmpty()) return@LaunchedEffect
            delay(250)
            matches = withContext(Dispatchers.Default) {
                channels.asSequence().filterNot { it.isAdult() }.flatMap { ch ->
                    epg.schedule(M3u.epgKeys(ch)).asSequence().filter { it.title.contains(text, true) }
                        .map { ch to it }
                }.toList().sortedBy { it.second.start }
            }
        }
        Column(Modifier.fillMaxWidth().background(Bg).padding(12.dp)) {
            TvTextField(query, { query = it }, appText(R.string.guide_lookup), Modifier.fillMaxWidth(), autoFocus = tv)
            PillButton(appText(R.string.close), { searching = false })
            if (matches?.isEmpty() == true) Text(appText(R.string.no_results), color = TextDim)
            LazyColumn(Modifier.weight(1f, false)) {
                items(matches.orEmpty()) { (ch, row) ->
                    val replay = if (ch.archive(row, now) != null) " · " + appText(R.string.guide_replay) else ""
                    val day = java.text.DateFormat.getDateInstance(java.text.DateFormat.SHORT).format(java.util.Date(row.start))
                    SettingsRow(row.title, "${ch.name} · $day ${row.start.hhmm()}–${row.stop.hhmm()}$replay") {
                        favoritesOnly = false
                        searchTab = false
                        inFilter = false
                        focusId = ch.id
                        show(row.start)
                        searching = false
                    }
                }
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .onPreviewKeyEvent { e ->
                if (!tv || visible.isEmpty() && !inFilter) return@onPreviewKeyEvent false
                val center = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (center) {
                    if (e.type == KeyEventType.KeyUp) {
                        if (!inFilter) playFocused() else if (searchTab) searching = true
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val index = visible.indexOfFirst { it.id == focusId }
                when (e.key) {
                    Key.DirectionUp -> {
                        if (inFilter) return@onPreviewKeyEvent false
                        if (index <= 0) inFilter = true
                        else focusId = visible[index - 1].id
                        true
                    }
                    Key.DirectionDown -> {
                        if (inFilter) { if (visible.isNotEmpty()) { inFilter = false; searchTab = false } }
                        else if (index in 0 until visible.lastIndex) focusId = visible[index + 1].id
                        true
                    }
                    Key.DirectionLeft -> {
                        if (inFilter) { if (searchTab) searchTab = false else favoritesOnly = false }
                        else {
                            val current = focusedSchedule.at(cursor)
                            val prev = if (current != null) {
                                focusedSchedule.getOrNull(focusedSchedule.indexOf(current) - 1)
                            } else {
                                focusedSchedule.lastOrNull { it.stop <= cursor }
                            }
                            if (prev != null) show(prev.start) else show(cursor - HALF_HOUR)
                        }
                        true
                    }
                    Key.DirectionRight -> {
                        if (inFilter) { if (favoritesOnly) searchTab = true else favoritesOnly = true }
                        else {
                            val next = focusedSchedule.firstOrNull { it.start > cursor }
                            if (next != null) show(next.start) else show(cursor + HALF_HOUR)
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 8.dp else 8.dp, bottom = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(appText(R.string.tv_guide), fontSize = if (tv) 22.sp else 20.sp, color = TextMain)
                Text(
                    when {
                        sync.updatingGuide() && epg.channels.isEmpty() -> appText(R.string.refreshing_guide)
                        channels.isEmpty() && state.playlists.isEmpty() -> appText(R.string.no_channels_141)
                        epg.channels.isEmpty() -> appText(R.string.the_program_guide_has_not_been)
                        else -> appText(R.string.now_1_s, now.hhmm())
                    },
                    fontSize = 14.sp,
                    color = TextDim,
                )
            }
        }
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            FilterChip(appText(R.string.all_channels), !favoritesOnly && !searchTab, if (inFilter && !favoritesOnly && !searchTab) filterFocus else null) {
                favoritesOnly = false
            }
            FilterChip(appText(R.string.favorites), favoritesOnly && !searchTab, if (inFilter && favoritesOnly && !searchTab) filterFocus else null) {
                favoritesOnly = true
            }
            FilterChip(appText(R.string.guide_lookup), searchTab, searchFocus.takeIf { inFilter && searchTab }) { searching = true }
            if (!tv && focused != null) PillButton(appText(reminderAction ?: R.string.watch_150), { playFocused() })
        }

        if (channels.isEmpty()) {
            val missing = state.playlists.isEmpty() && !sync.running
            Box(Modifier.weight(1f)) {
                EmptyState(
                    if (missing) appText(R.string.no_channels_141) else appText(R.string.the_program_guide_has_not_been),
                    if (missing) appText(R.string.add_a_playlist_in_iptv_first) else "",
                )
            }
            return@Column
        }
        if (visible.isEmpty()) {
            Box(Modifier.weight(1f)) { EmptyState(appText(R.string.no_favorite_channels), appText(R.string.hold_ok_on_a_channel_in)) }
            return@Column
        }

        TimeRuler(origin, spanMs, nameWidth, Modifier.padding(horizontal = pad))

        LazyColumn(
            Modifier.weight(1f).padding(horizontal = pad),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            items(visible, key = { it.id }) { ch ->
                val schedule = epg.schedule(M3u.epgKeys(ch))
                val onAir = schedule.filter { it.stop > origin && it.start < origin + spanMs }
                val selectedChannel = ch.id == focusId
                val gap = selectedChannel && onAir.isNotEmpty() && onAir.none { cursor in it.start until it.stop }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(if (tv) 46.dp else 52.dp)
                        .then(
                            if (gap && !inFilter) {
                                Modifier.focusRequester(cellFocus).focusProperties { canFocus = true }
                            } else {
                                Modifier
                            },
                        ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ChannelName(ch, nameWidth, selectedChannel, tv)
                    BoxWithConstraints(
                        Modifier.weight(1f).fillMaxHeight().clip(RectangleShape),
                    ) {
                        val span = spanMs.toFloat()
                        if (onAir.isEmpty()) {
                            ProgramBlock(
                                program = null,
                                tv = tv,
                                selected = selectedChannel,
                                focusRequester = if (selectedChannel && onAir.isEmpty() && !inFilter) cellFocus else null,
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                focusId = ch.id
                            }
                        } else {
                            onAir.forEach { item ->
                                val start = maxOf(item.start, origin)
                                val end = minOf(item.stop, origin + spanMs)
                                val x = maxWidth * ((start - origin).toFloat() / span)
                                val w = (maxWidth * ((end - start).toFloat() / span)).coerceAtLeast(28.dp)
                                val selected = selectedChannel && cursor in item.start until item.stop
                                ProgramBlock(
                                    program = item,
                                    reminder = Reminders.find(ch, item) != null,
                                    compact = w < 56.dp,
                                    tv = tv,
                                    selected = selected,
                                    focusRequester = if (selected && !inFilter) cellFocus else null,
                                    modifier = Modifier.offset(x = x).width(w).fillMaxHeight().zIndex(1f),
                                ) {
                                    if (focusId == ch.id && cursor in item.start until item.stop) playFocused()
                                    else {
                                        focusId = ch.id
                                        show(item.start)
                                    }
                                }
                            }
                        }
                        if (now in origin until origin + spanMs) {
                            val x = maxWidth * ((now - origin).toFloat() / span)
                            Box(
                                Modifier
                                    .offset(x = x)
                                    .width(2.dp)
                                    .fillMaxHeight()
                                    .background(Accent)
                                    .zIndex(2f),
                            )
                        }
                    }
                }
            }
        }
        Text(
            when {
                focused == null -> ""
                program == null -> appText(R.string.label_1_s_no_guide, focused.name)
                else -> (if (focused.archive(program, now) != null) appText(R.string.guide_replay) + " · " else "") + "${focused.name} · ${program.start.hhmm()}–${program.stop.hhmm()} · ${program.title}"
            },
            modifier = Modifier.fillMaxWidth().padding(horizontal = pad, vertical = 2.dp)
                .then(if (tv) Modifier else Modifier.heightIn(max = 96.dp).verticalScroll(rememberScrollState())),
            fontSize = 14.sp,
            color = TextMain,
            maxLines = if (tv) 1 else Int.MAX_VALUE,
            overflow = TextOverflow.Ellipsis,
        )
        if (tv) HintBar(listOf("↑ ↓" to appText(R.string.channels), "← →" to appText(R.string.time), "OK" to appText(reminderAction ?: R.string.watch)))
    }
}

@Composable
private fun TimeRuler(origin: Long, spanMs: Long, nameWidth: Dp, modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().height(20.dp), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.width(nameWidth))
        BoxWithConstraints(Modifier.weight(1f).fillMaxHeight().clip(RectangleShape)) {
            val span = spanMs.toFloat()
            var t = origin
            val end = origin + spanMs
            while (t < end) {
                val x = maxWidth * ((t - origin).toFloat() / span)
                Text(
                    t.hhmm(),
                    modifier = Modifier.offset(x = x),
                    fontSize = 12.sp,
                    color = TextDim,
                    maxLines = 1,
                )
                t += HALF_HOUR
            }
        }
    }
}

@Composable
private fun FilterChip(text: String, selected: Boolean, focusRequester: FocusRequester?, onClick: () -> Unit) {
    Text(
        text,
        color = TextMain,
        fontSize = 14.sp,
        modifier = Modifier
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { canFocus = focusRequester != null }
            .buttonSurface(selected)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 6.dp),
    )
}

@Composable
private fun ChannelName(ch: TvChannel, width: Dp, selected: Boolean, tv: Boolean) {
    Row(Modifier.width(width).padding(end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(40.dp, 26.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xFF0B0E12)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch.logo.isNotBlank()) {
                AsyncImage(ch.logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(2.dp))
            } else {
                Text(ch.name.take(2), fontSize = 11.sp, color = TextDim)
            }
        }
        Text(
            ch.name,
            modifier = Modifier.padding(start = 8.dp).weight(1f),
            fontSize = 13.sp,
            color = if (selected) Accent else TextMain,
            maxLines = if (tv) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ProgramBlock(
    program: Program?,
    tv: Boolean,
    selected: Boolean,
    focusRequester: FocusRequester?,
    modifier: Modifier = Modifier,
    reminder: Boolean = false,
    compact: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(6.dp)
    val background = when {
        reminder && selected -> Color(0xFF256152)
        reminder -> Color(0xFF164339)
        selected -> Color(0xFF3C4E6B)
        else -> Panel
    }
    val bellOnly = reminder && compact
    val title = program?.title ?: appText(R.string.no_listings)
    val marked = if (reminder) appText(R.string.epg_saved) else null
    Row(
        modifier
            .padding(horizontal = 1.dp, vertical = 2.dp)
            .then(if (focusRequester != null) Modifier.focusRequester(focusRequester) else Modifier)
            .focusProperties { canFocus = focusRequester != null }
            .clip(shape)
            .background(background)
            .tvClickable(shape, onClick)
            .then(if (marked == null) Modifier else Modifier.semantics {
                stateDescription = marked
                if (bellOnly) contentDescription = title
            })
            .padding(horizontal = if (bellOnly) 3.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = if (bellOnly) Arrangement.Center else Arrangement.spacedBy(4.dp),
    ) {
        if (reminder) Icon(Icons.Filled.Notifications, null, Modifier.size(17.dp), tint = Accent)
        if (!bellOnly) Text(
            title,
            fontSize = 13.sp,
            color = if (program == null) TextDim else TextMain,
            maxLines = if (tv) 1 else 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun Epg.schedule(keys: Collection<String>): List<Program> =
    keys.firstNotNullOfOrNull { key -> programs(key).takeIf { it.isNotEmpty() } }.orEmpty()

private fun List<Program>.at(time: Long): Program? =
    firstOrNull { time in it.start until it.stop }

private fun alignHalfHour(ms: Long): Long {
    val cal = Calendar.getInstance()
    cal.timeInMillis = ms
    cal.set(Calendar.SECOND, 0)
    cal.set(Calendar.MILLISECOND, 0)
    val minute = cal.get(Calendar.MINUTE)
    cal.set(Calendar.MINUTE, if (minute < 30) 0 else 30)
    return cal.timeInMillis
}
