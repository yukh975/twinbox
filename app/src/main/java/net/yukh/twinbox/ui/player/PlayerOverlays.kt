package net.yukh.twinbox.ui.player

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.buttonSurface
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.automirrored.filled.PlaylistPlay
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Subtitles
import androidx.compose.material.icons.filled.Audiotrack
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.tvSafeAreaPadding
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain
import java.util.Locale

internal fun Long.clock(): String {
    val total = this / 1000
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
}

/**
 * Телефонный OSD в духе Kodi Estuary: инфо сверху, прогресс и транспорт снизу.
 * Только нужное — без плагинов и лишних бейджей.
 */
@Composable
fun PhonePlayerChrome(
    title: String,
    subtitle: String,
    logoUrl: String = "",
    quality: String = "",
    playing: Boolean,
    isLive: Boolean,
    positionMs: Long = 0L,
    durationMs: Long = 0L,
    tracks: List<TrackChoice> = emptyList(),
    currentAudio: Int = 0,
    currentSubs: Int = 0,
    onBack: () -> Unit,
    onPlayPause: () -> Unit = {},
    onPreviousFile: (() -> Unit)?,
    onNextFile: (() -> Unit)?,
    onQueue: (() -> Unit)? = null,
    onRewind: () -> Unit = {},
    onForward: () -> Unit = {},
    onStop: () -> Unit = {},
    onSeek: (Long) -> Unit = {},
    onJump: (() -> Unit)? = null,
    onLastChannel: (() -> Unit)?,
    onPrevChannel: () -> Unit = {},
    onNextChannel: () -> Unit = {},
    onChannelList: () -> Unit = {},
    infoEnabled: Boolean = false,
    onStreamInfo: () -> Unit,
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    onViewMode: () -> Unit,
    onTimer: () -> Unit,
    onPickTrack: (TrackChoice?) -> Unit = {},
) {
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // Use current density even when a foldable changes scale without changing pixel bounds.
        val density = androidx.compose.ui.platform.LocalDensity.current
        val availableWidth = with(density) { constraints.maxWidth.toDp() }
        val availableHeight = with(density) { constraints.maxHeight.toDp() }
        val compactHeader = availableWidth < 440.dp
        val showLogo = logoUrl.isNotBlank() && availableWidth >= 540.dp
        val actionGap = if (availableWidth >= 480.dp) 16.dp else 8.dp
        val target = if (availableWidth >= 480.dp) 52.dp else 48.dp
        val headerTextHeight = availableHeight * 0.30f
        // Keep the empty center transparent to the video gesture handler.
        // Only actual controls should intercept touches while the panel is visible.
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp)
                .background(Color(0xF013181B), RoundedCornerShape(10.dp))
                .padding(8.dp),
        ) {
            val heading: @Composable (Modifier) -> Unit = { modifier ->
                Column(
                    modifier
                        .heightIn(max = headerTextHeight)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(title, fontSize = 16.sp, color = TextMain)
                    if (subtitle.isNotBlank()) {
                        Text(subtitle, fontSize = 13.sp, color = Color(0xFFE0E4E1))
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                PhoneIconButton(Icons.AutoMirrored.Filled.ArrowBack, appText(R.string.back_164), onBack)
                Spacer(Modifier.width(10.dp))
                if (showLogo) {
                    AsyncImage(
                        logoUrl, null,
                        modifier = Modifier
                            .width(44.dp)
                            .height(28.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(10.dp))
                }
                if (compactHeader) Spacer(Modifier.weight(1f)) else heading(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(actionGap)) {
                    if (isLive && onToggleFavorite != null) {
                        PhoneIconButton(
                            if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                            appText(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                            onToggleFavorite, target,
                        )
                    }
                    Box(
                        Modifier.size(target).buttonSurface()
                            .then(if (infoEnabled) Modifier.background(Accent) else Modifier)
                            .toggleable(infoEnabled, role = Role.Switch) { onStreamInfo() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            if (infoEnabled) Icons.Filled.Info else Icons.Outlined.Info,
                            appText(R.string.stream_info),
                            tint = if (infoEnabled) Bg else TextMain,
                            modifier = Modifier.size(26.dp),
                        )
                    }
                    if (onQueue != null) PhoneIconButton(Icons.AutoMirrored.Filled.PlaylistPlay, appText(R.string.video_queue), onQueue, target)
                    PhoneIconButton(Icons.Filled.Bedtime, appText(R.string.sleep_timer), onTimer, target)
                    PhoneIconButton(Icons.Filled.Settings, appText(R.string.video_view_mode), onViewMode, target)
                }
            }
            if (compactHeader) heading(Modifier.fillMaxWidth().padding(top = 4.dp))
            // Keep diagnostics outside the scrollable guide text on narrow screens.
            if (quality.isNotBlank()) {
                Text(
                    quality, fontSize = 14.sp, color = Color.White,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xE6000000))))
                .padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            if (!isLive && durationMs > 0) {
                PhoneSeekBar(positionMs, durationMs, onSeek, onJump)
            }
            Row(
                Modifier.fillMaxWidth().padding(top = if (!isLive && durationMs > 0) 4.dp else 0.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (isLive) {
                    // Как пульт: вверх = следующий канал, вниз = предыдущий.
                    onLastChannel?.let { PhoneIconButton(Icons.Filled.SkipPrevious, appText(R.string.previous_channel), it) }
                    PhoneIconButton(Icons.Filled.KeyboardArrowDown, "CH−", onPrevChannel)
                    PhoneIconButton(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        appText(if (playing) R.string.pause else R.string.play),
                        onPlayPause,
                    )
                    PhoneIconButton(Icons.AutoMirrored.Filled.List, appText(R.string.list_234), onChannelList)
                    PhoneIconButton(Icons.Filled.KeyboardArrowUp, "CH+", onNextChannel)
                } else {
                    if (onPreviousFile != null) PhoneIconButton(Icons.Filled.SkipPrevious, appText(R.string.previous), onPreviousFile)
                    PhoneIconButton(Icons.Filled.FastRewind, appText(R.string.back_164), onRewind)
                    PhoneIconButton(
                        if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        if (playing) appText(R.string.pause) else appText(R.string.play),
                        onPlayPause,
                    )
                    PhoneIconButton(Icons.Filled.FastForward, appText(R.string.forward), onForward)
                    PhoneIconButton(Icons.Filled.Stop, appText(R.string.stop), onStop)
                    if (onNextFile != null) PhoneIconButton(Icons.Filled.SkipNext, appText(R.string.next), onNextFile)
                }
            }
            val audio = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            val subs = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
            if ((!isLive && (audio.size > 1 || subs.isNotEmpty())) || (isLive && audio.size > 1)) {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TrackSwitchBar(
                        tracks = tracks,
                        currentAudio = currentAudio,
                        currentSubs = currentSubs,
                        focusRequester = null,
                        onPick = onPickTrack,
                        subtitles = !isLive,
                    )
                }
            }
        }
    }
}

@Composable
private fun PhoneIconButton(icon: ImageVector, label: String, onClick: () -> Unit, size: androidx.compose.ui.unit.Dp = 42.dp) {
    Box(
        Modifier.size(size).buttonSurface().clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, label, tint = TextMain, modifier = Modifier.size(23.dp))
    }
}

@Composable
private fun PhoneSeekBar(positionMs: Long, durationMs: Long, onSeek: (Long) -> Unit, onJump: (() -> Unit)?) {
    var dragging by remember { mutableFloatStateOf(Float.NaN) }
    val shown = if (dragging.isNaN()) positionMs.toFloat() else dragging
    val max = durationMs.toFloat().coerceAtLeast(1f)
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = shown.coerceIn(0f, max),
            onValueChange = { dragging = it },
            onValueChangeFinished = {
                if (!dragging.isNaN()) onSeek(dragging.toLong())
                dragging = Float.NaN
            },
            valueRange = 0f..max,
            colors = SliderDefaults.colors(
                thumbColor = Accent,
                activeTrackColor = Accent,
                inactiveTrackColor = Color(0x55FFFFFF),
            ),
            modifier = Modifier.fillMaxWidth().height(28.dp),
        )
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text((if (dragging.isNaN()) positionMs else dragging.toLong()).clock(), fontSize = 12.sp, color = TextMain)
            Spacer(Modifier.weight(1f))
            if (onJump != null) PhoneIconButton(Icons.Filled.Schedule, appText(R.string.jump_time), onJump, 40.dp)
            Text(durationMs.clock(), fontSize = 12.sp, color = TextDim)
        }
    }
}

@Composable
fun PlayerOsd(
    channel: TvChannel?,
    share: Share?,
    smbPath: String?,
    playing: Boolean,
    epgText: String,
    epgDesc: String = "",
    quality: String = "",
    networkTitle: String? = null,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .tvSafeAreaPadding()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(0xE60B0E12))
            .padding(horizontal = 20.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (channel != null) {
                if (channel.logo.isNotBlank()) {
                    AsyncImage(
                        channel.logo, null,
                        modifier = Modifier.width(90.dp).height(56.dp).clip(RoundedCornerShape(6.dp)),
                    )
                    Spacer(Modifier.width(16.dp))
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (channel.number != null) {
                            Box(
                                Modifier.clip(RoundedCornerShape(4.dp)).background(Color(0xFF2A3442)).padding(horizontal = 7.dp, vertical = 1.dp),
                            ) { Text("${channel.number}", fontSize = 13.sp, color = Accent) }
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(channel.name, fontSize = 26.sp, color = TextMain, maxLines = 1)
                    }
                    if (epgText.isNotBlank()) {
                        Text(epgText, fontSize = 16.sp, color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (epgDesc.isNotBlank()) {
                        Text(
                            epgDesc, fontSize = 14.sp, color = TextDim, maxLines = 3, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.widthIn(max = 900.dp).padding(top = 6.dp),
                        )
                    }
                    if (quality.isNotBlank()) {
                        Text(quality, fontSize = 14.sp, color = Accent, modifier = Modifier.padding(top = 6.dp))
                    }
                }
            } else {
                Column {
                    Text(networkTitle ?: smbPath?.substringAfterLast('/').orEmpty(), fontSize = 24.sp, color = TextMain, maxLines = 1)
                    Text(share?.name.orEmpty(), fontSize = 14.sp, color = TextDim)
                    if (quality.isNotBlank()) Text(quality, fontSize = 14.sp, color = Accent)
                }
            }
            Spacer(Modifier.weight(1f))
            if (channel == null && !playing) Text(appText(R.string.paused), fontSize = 22.sp, color = Accent)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun FileControls(
    menu: Boolean,
    playing: Boolean,
    positionMs: Long,
    durationMs: Long,
    tracks: List<TrackChoice>,
    currentAudio: Int,
    currentSubs: Int,
    playFocus: FocusRequester,
    timerFocus: FocusRequester,
    queueFocus: FocusRequester? = null,
    onJump: (() -> Unit)? = null,
    jumpFocus: FocusRequester? = null,
    viewModeFocus: FocusRequester,
    onPreviousFile: (() -> Unit)?,
    onNextFile: (() -> Unit)?,
    onQueue: (() -> Unit)? = null,
    onRewind: () -> Unit,
    onPlayPause: () -> Unit,
    onStop: () -> Unit,
    onForward: () -> Unit,
    onPickTrack: (TrackChoice?) -> Unit,
    onViewMode: () -> Unit,
    onTimer: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xB3000000), Color(0xF2000000))))
            .tvSafeAreaPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        if (durationMs > 0) {
            ProgressBar((positionMs.toFloat() / durationMs).coerceIn(0f, 1f))
            Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
                Text(positionMs.clock(), fontSize = 13.sp, color = TextMain)
                Spacer(Modifier.weight(1f))
                Text(durationMs.clock(), fontSize = 13.sp, color = TextDim)
            }
        }
        if (!menu) return@Column
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            if (onPreviousFile != null) ControlButton(Icons.Filled.SkipPrevious, appText(R.string.previous), onPreviousFile)
            ControlButton(Icons.Filled.FastRewind, appText(R.string.back_164), onRewind)
            ControlButton(
                if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                if (playing) appText(R.string.pause) else appText(R.string.play),
                onPlayPause,
                playFocus,
            )
            ControlButton(Icons.Filled.Stop, appText(R.string.stop), onStop)
            ControlButton(Icons.Filled.FastForward, appText(R.string.forward), onForward)
            if (onNextFile != null) ControlButton(Icons.Filled.SkipNext, appText(R.string.next), onNextFile)
            if (onJump != null) ControlButton(Icons.Filled.Schedule, appText(R.string.jump_time), onJump, jumpFocus)
            if (onQueue != null) ControlButton(Icons.AutoMirrored.Filled.PlaylistPlay, appText(R.string.video_queue), onQueue, queueFocus)
            ControlButton(Icons.Filled.Bedtime, appText(R.string.sleep_timer), onTimer, timerFocus)
            ControlButton(Icons.Filled.AspectRatio, appText(R.string.video_view_mode), onViewMode, viewModeFocus)
            val audio = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
            val subs = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
            if (audio.size > 1) {
                ControlButton(Icons.Filled.Audiotrack,
                    appText(R.string.audio) + (audio.getOrNull(currentAudio)?.short ?: "−"),
                    { onPickTrack(audio[(currentAudio + 1) % audio.size]) })
            }
            if (subs.isNotEmpty()) {
                val label = subs.getOrNull(currentSubs)?.short
                ControlButton(Icons.Filled.Subtitles,
                    if (label == null) appText(R.string.subtitles_off) else appText(R.string.subtitles_1_s, label),
                    { onPickTrack(subs.getOrNull(currentSubs + 1)) })
            }
        }
    }
}

@Composable
private fun ControlButton(icon: ImageVector, caption: String, onClick: () -> Unit, focusRequester: FocusRequester? = null) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    Column(Modifier.width(80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                .size(42.dp)
                .buttonSurface()
                .clickable(src, indication = null, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, caption, tint = TextMain, modifier = Modifier.size(23.dp))
        }
        Text(caption, fontSize = 12.sp, minLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = if (focused) TextMain else TextDim, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
    }
}

@Composable
private fun ProgressBar(fraction: Float) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(Color(0x55FFFFFF))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Accent))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun TrackSwitchBar(
    tracks: List<TrackChoice>,
    currentAudio: Int,
    currentSubs: Int,
    focusRequester: FocusRequester?,
    onPick: (TrackChoice?) -> Unit,
    modifier: Modifier = Modifier,
    subtitles: Boolean = true,
) {
    val audio = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_AUDIO }
    val subs = tracks.filter { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
    FlowRow(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (audio.size > 1) {
            PillButton(appText(R.string.audio) + (audio.getOrNull(currentAudio % audio.size)?.short ?: "−"), onClick = {
                onPick(audio[(currentAudio + 1) % audio.size])
            }, focusRequester = focusRequester)
        }
        if (subtitles && subs.isNotEmpty()) {
            val label = subs.getOrNull(currentSubs)?.short
            PillButton(if (label == null) appText(R.string.subtitles_off) else appText(R.string.subtitles_1_s, label), onClick = {
                onPick(subs.getOrNull(currentSubs + 1))
            }, focusRequester = if (audio.size > 1) null else focusRequester)
        }
    }
}

@Composable
fun ChannelListOverlay(
    channels: List<TvChannel>,
    remoteNumbers: IntArray? = null,
    selectedIndex: Int,
    epgNow: (TvChannel) -> String,
    onPick: (TvChannel) -> Unit,
    onClose: () -> Unit,
) {
    val phone = !isTvDevice()
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    LaunchedEffect(Unit) {
        if (selectedIndex >= 0) listState.scrollToItem((selectedIndex - 3).coerceAtLeast(0))
        focus.requestWhenReady()
    }
    if (phone) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Color(0xF20B0E12))
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .padding(horizontal = 12.dp, vertical = 8.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(appText(R.string.channels_244), fontSize = 18.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text("${channels.size}", fontSize = 13.sp, color = TextDim, modifier = Modifier.padding(end = 12.dp))
                PillButton(appText(R.string.close), onClose)
            }
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(2.dp)) {
                itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                    OverlayRow(
                        title = ch.name,
                        subtitle = epgNow(ch),
                        number = ch.number?.toString().orEmpty(),
                        selected = i == selectedIndex,
                        focusRequester = if (i == selectedIndex || (selectedIndex < 0 && i == 0)) focus else null,
                        onClick = { onPick(ch) },
                        compact = true,
                    )
                }
            }
        }
    } else {
        val sidebarWidth = (LocalConfiguration.current.screenWidthDp.dp * 0.25f).coerceAtMost(240.dp)
        Row(Modifier.fillMaxSize().background(Color(0xE60B0E12)).tvSafeAreaPadding()) {
            Column(Modifier.weight(1f).padding(12.dp)) {
                Text(appText(R.string.channels_244), fontSize = 24.sp, color = TextMain)
                Text(appText(R.string.channels_1_s_246, channels.size), fontSize = 13.sp, color = TextDim, modifier = Modifier.padding(bottom = 12.dp))
                LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(channels, key = { _, c -> c.id }) { i, ch ->
                        OverlayRow(
                            title = ch.name,
                            subtitle = epgNow(ch),
                            number = (remoteNumbers?.get(i)?.takeIf { it > 0 } ?: ch.number)?.toString().orEmpty(),
                            selected = i == selectedIndex,
                            focusRequester = if (i == selectedIndex || (selectedIndex < 0 && i == 0)) focus else null,
                            onClick = { onPick(ch) },
                        )
                    }
                }
            }
            Column(
                Modifier.width(sidebarWidth).fillMaxHeight().padding(8.dp),
                verticalArrangement = Arrangement.Top,
            ) {
                PillButton(appText(R.string.close), onClose)
            }
        }
    }
}

@Composable
private fun OverlayRow(
    title: String,
    subtitle: String,
    number: String,
    selected: Boolean,
    focusRequester: FocusRequester?,
    onClick: () -> Unit,
    compact: Boolean = false,
) {
    val tv = isTvDevice()
    FocusRow(
        onClick = onClick,
        focusRequester = focusRequester,
        background = if (selected) Color(0xFF1B2430) else Color.Transparent,
        padding = PaddingValues(horizontal = if (compact) 10.dp else 14.dp, vertical = if (compact) 6.dp else 8.dp),
    ) { focused ->
        if (number.isNotBlank()) {
            Text(
                number,
                Modifier.width(if (compact) 36.dp else 48.dp),
                fontSize = if (compact) 12.sp else 14.sp,
                color = if (focused) Accent else TextDim,
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = if (compact) 15.sp else 17.sp,
                color = if (focused) Accent else TextMain,
                maxLines = if (tv) 1 else Int.MAX_VALUE,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    fontSize = if (compact) 11.sp else 12.sp,
                    color = TextDim,
                    maxLines = if (tv) 1 else Int.MAX_VALUE,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ResumeDialog(
    title: String,
    positionMs: Long,
    durationMs: Long,
    onResume: () -> Unit,
    onRestart: () -> Unit,
) {
    val phone = !isTvDevice()
    val resumeFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) { resumeFocus.requestWhenReady() }
    Row(
        Modifier
            .fillMaxSize()
            .background(Color(0xF20B0E12))
            .tvSafeAreaPadding()
            .then(if (phone) Modifier.windowInsetsPadding(WindowInsets.safeDrawing) else Modifier),
    ) {
        if (!phone) {
            Column(Modifier.fillMaxHeight().width(34.dp).background(Accent.copy(alpha = 0.6f))) {}
        }
        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    top = if (phone) 28.dp else 18.dp,
                    end = 20.dp,
                    bottom = 12.dp,
                ),
        ) {
            Text(
                appText(R.string.resume_playback),
                fontSize = if (phone) 22.sp else 30.sp,
                color = TextMain,
                maxLines = if (phone) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                title,
                fontSize = if (phone) 13.sp else 15.sp,
                color = TextDim,
                modifier = Modifier.padding(top = 6.dp),
                maxLines = if (phone) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(if (phone) 16.dp else 22.dp))
            Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x33FFFFFF))) {
                val frac = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                Box(Modifier.fillMaxWidth(frac).fillMaxHeight().background(Accent))
            }
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Text(positionMs.clock(), fontSize = 14.sp, color = Accent)
                Spacer(Modifier.weight(1f))
                Text(
                    if (durationMs > 0) appText(R.string.time_left) + (durationMs - positionMs).clock() else "",
                    fontSize = 14.sp,
                    color = TextDim,
                )
            }
            Spacer(Modifier.height(if (phone) 20.dp else 30.dp))
            if (phone) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PillButton(appText(R.string.resume_at) + positionMs.clock(), onResume, focusRequester = resumeFocus)
                    PillButton(appText(R.string.play_from_beginning), onRestart)
                }
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillButton(appText(R.string.resume_at) + positionMs.clock(), onResume, focusRequester = resumeFocus)
                    PillButton(appText(R.string.play_from_beginning), onRestart)
                }
            }
        }
    }
}


@Composable
internal fun PlayerOptionsBack(onBack: () -> Unit) {
    Row(
        Modifier.buttonSurface().clickable(onClick = onBack)
            .heightIn(min = 48.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = TextMain)
        Text(appText(R.string.back_164), color = TextMain, fontSize = 16.sp)
    }
}
