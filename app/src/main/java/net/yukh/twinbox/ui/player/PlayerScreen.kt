package net.yukh.twinbox.ui.player

import net.yukh.twinbox.ui.common.LocalAmbient
import net.yukh.twinbox.ui.common.SilenceNavigation
import net.yukh.twinbox.ui.common.wakeFocus
import net.yukh.twinbox.ui.common.keepPresentationAwake
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.util.Log
import android.os.SystemClock
import net.yukh.twinbox.ui.settings.ChoiceScreen
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.rtsp.RtspMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.exoplayer.trackselection.AdaptiveTrackSelection
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.iptvBufferSeconds
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.FileBehavior
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.iptv.hhmm
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.net.legacyFormat
import net.yukh.twinbox.data.watchedThreshold
import net.yukh.twinbox.net.resolveRam
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.orderedBy
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.tvSafeAreaPadding
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.iptv.ALL_CHANNELS
import net.yukh.twinbox.ui.iptv.channelsInGroup
import net.yukh.twinbox.iptv.isAdult
import net.yukh.twinbox.iptv.previousPlayable
import net.yukh.twinbox.ui.settings.VideoViewModeScreen
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.TextMain


private const val UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Twinbox/1.0"

@Composable
internal fun PlayerScreen(
    repo: AppRepo,
    proxy: SmbProxy,
    channelId: String?,
    shareId: String?,
    smbPath: String?,
    onExit: () -> Unit,
    onSwitchChannel: (TvChannel) -> Unit,
    onNext: (String) -> Unit,
    networkMedia: NetworkMedia? = null,
    queue: VideoQueue? = null,
    automatic: Boolean = false,
    temporary: TemporaryVideo? = null,
) {
    if (channelId != null) {
        val mode by repo.parental.mode.collectAsState()
        if (mode == net.yukh.twinbox.data.PinMode.LOCKED &&
            repo.sourceChannels.value.any { it.id == channelId && it.isAdult() }) {
            LaunchedEffect(channelId) { onExit() }
            return
        }
    }
    SilenceNavigation()
    remember { PlayerUiState(temporary) }.Content(
        repo, proxy, channelId, shareId, smbPath, onExit, onSwitchChannel, onNext, networkMedia, queue, automatic,
    )
}

// Keep the lifetime of unkeyed player state while avoiding the Android DEX register
// limit in this composable. Source-specific state remains keyed inside Content.
private class PlayerUiState(val temporary: TemporaryVideo?) {
    var temporaryStarted = false
    var listOpen by mutableStateOf(false)
    var error by mutableStateOf("")
    var attempt by mutableIntStateOf(0)
    var started by mutableStateOf(false)
    var reconnects by mutableIntStateOf(0)
    var unavailable by mutableStateOf(false)
    var positionMs by mutableLongStateOf(0L)
    var durationMs by mutableLongStateOf(C.TIME_UNSET)
    var playing by mutableStateOf(true)
    var tracks by mutableStateOf<List<TrackChoice>>(emptyList())
    var quality by mutableStateOf("")
    var videoSize by mutableStateOf(VideoSize.UNKNOWN)
    var currentAudio by mutableIntStateOf(0)
    var currentSubs by mutableIntStateOf(-1)
    var rootFocused by mutableStateOf(false)
    var barFocused by mutableStateOf(false)
    var timerOpen by mutableStateOf(false)
    var stopAtEnd by mutableStateOf(false)
    var countdown by mutableStateOf<String?>(null)
    var external by mutableStateOf<String?>(null)
    var externalMenu by mutableStateOf(false)
    var sidecars by mutableStateOf<List<String>>(emptyList())
    var scaleOpen by mutableStateOf(false)
    var jumpOpen by mutableStateOf(false)
    val jumpFocus = FocusRequester()
    var queueOpen by mutableStateOf(false)
    var keyTick by mutableIntStateOf(0)
    var backEaten by mutableStateOf(false)
    var okHeld by mutableStateOf(false)
    val focusRoot = FocusRequester()
    val retryFocus = FocusRequester()
    val queueFocus = FocusRequester()
    val timerFocus = FocusRequester()
    var returnControl by mutableStateOf<FocusRequester?>(null)
    val viewModeFocus = FocusRequester()
    val playFocus = FocusRequester()
}

@Composable
private fun PlayerUiState.Content(
    repo: AppRepo,
    proxy: SmbProxy,
    channelId: String?,
    shareId: String?,
    smbPath: String?,
    onExit: () -> Unit,
    onSwitchChannel: (TvChannel) -> Unit,
    onNext: (String) -> Unit,
    networkMedia: NetworkMedia?,
    queue: VideoQueue?,
    automatic: Boolean,
) {
    val channels by repo.channels.collectAsStateWithLifecycle()
    val epg by repo.epg.collectAsStateWithLifecycle()
    val state by repo.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val channel: TvChannel? = remember(channelId, channels) { channels.firstOrNull { it.id == channelId } }
    val share: Share? = remember(shareId, state.shares) { state.shares.firstOrNull { it.id == shareId } }
    val isTv = channel != null
    val phone = !isTvDevice()
    val ambient = LocalAmbient.current
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val foreground = lifecycleState.isAtLeast(Lifecycle.State.RESUMED) && ambient?.sleeping != true
    var initiated by remember(channelId) { mutableStateOf(!automatic) }
    val rtsp = networkMedia?.url?.startsWith("rtsp:", ignoreCase = true) == true
    val stream = networkMedia != null && temporary == null
    // Remote controls depend on the route even while the share list is being restored.
    val filePlayback = (shareId != null && smbPath != null) || temporary != null
    val stopInBackground = rtsp || (!phone && (channelId != null || networkMedia != null))
    val previousChannel = remember(channel, channels, state.recentChannels) {
        channel?.let { channels.previousPlayable(it, state.recentChannels) }
    }

    var overlay by remember(channelId, shareId, smbPath, networkMedia) { mutableStateOf(PlayerOverlay.STARTUP) }
    val osd = overlay != PlayerOverlay.HIDDEN
    val skipChain = remember(channelId) { if (channelId != null && channelId == repo.skipTarget) repo.skipChain else 0 }

    val queueGeneration = remember(queue) { queue?.generation ?: 0 }
    val resumeAt = remember(shareId, smbPath) {
        if (queue != null) 0L else temporary?.positionMs ?: repo.resumePosition(shareId, smbPath)
    }
    var startChoice by remember(shareId, smbPath) { mutableStateOf(filePlayback && resumeAt > 0 && state.fileBehavior == FileBehavior.ASK) }

    var neighbors by remember(share, smbPath) { mutableStateOf(temporary?.previous to temporary?.next) }
    LaunchedEffect(share, smbPath) {
        if (share == null || smbPath == null) return@LaunchedEffect
        val dir = smbPath.substringBeforeLast('/', "")
        val items = repo.media.cached(share, dir) ?: runCatching { repo.media.list(share, dir) }.getOrNull()
            ?: return@LaunchedEffect
        sidecars = subtitleFiles(smbPath, items)
        if (queue != null) return@LaunchedEffect
        val current = items.firstOrNull { it.path == smbPath } ?: return@LaunchedEffect
        val ordering = state.folderLayouts[net.yukh.twinbox.data.favoriteKey(share.id, dir)]?.order ?: state.smbOrder
        val files = items.orderedBy(ordering).filter { it.isPlayable && it.isVideo == current.isVideo }
        val index = files.indexOf(current)
        if (index >= 0) neighbors = files.getOrNull(index - 1)?.path to files.getOrNull(index + 1)?.path
    }

    val bufferSec = remember {
        val settings = repo.state.value
        when {
            stream -> 2
            channelId != null -> settings.iptvBufferSeconds()
            else -> settings.bufferSec
        }
    }
    val iptvLoad = remember {
        if (isTv) {
            val runtime = Runtime.getRuntime()
            iptvLoadControl(bufferSec, iptvMemoryBudget(runtime.maxMemory(), runtime.totalMemory() - runtime.freeMemory()))
        } else null
    }
    val format = remember(channelId, smbPath, networkMedia) {
        if (channelId == null) legacyFormat(smbPath, networkMedia) else null
    }
    val directory = if (shareId != null && smbPath != null)
        shareId + "|" + smbPath.substringBeforeLast('/', "") else null
    val audioOffset = state.audioDelayMs.coerceIn(-1000, 1000) * 1000L
    val subOffset = state.subtitleDelayMs.coerceIn(-5000, 5000) * 1000L
    val speed = if (filePlayback) state.speedPercent.coerceIn(50, 200) / 100f else 1f
    val legacy = remember { if (format != null) LegacyPlayer(context, !startChoice, format, audioOffset, subOffset, speed) else null }
    val exo = remember {
        if (legacy != null) return@remember null
        createPlayer(context, state.preferredAudio, iptvLoad, stream, rtsp, bufferSec * 1000, startChoice, audioOffset, subOffset)
            .apply { if (speed != 1f) setPlaybackSpeed(speed) }
    }

    val playback = remember { legacy ?: Media3Playback(checkNotNull(exo)) }
    if (exo != null) DisposableEffect(exo, isTv) {
        val guard = if (isTv) PausedLiveWindow(exo) else null
        if (guard != null) exo.addListener(guard)
        onDispose { if (guard != null) exo.removeListener(guard) }
    }
    val capture = remember(exo) { ResumePreview(repo.previews) }
    var fileSession by remember(exo) { mutableLongStateOf(0L) }
    val credits = remember(exo, shareId, smbPath) {
        if (temporary != null) CreditsSkip(state.watchedThreshold(), temporary::finish)
        else if (shareId != null && smbPath != null && smbPath.substringAfterLast('.', "").lowercase() in SmbItem.VIDEO_EXT) {
            CreditsSkip(state.watchedThreshold()) { repo.markWatched(shareId, smbPath) }
        } else null
    }
    fun savePosition() {
        // Pause, Back and disposal must not restore a resume point after skipping credits.
        if (credits?.completed == true) return
        if (isTv || startChoice) return
        if (temporary != null) {
            if (temporaryStarted && playback.canSeek && !playback.ended) temporary.save(playback.currentPosition)
            return
        }
        if (share == null || smbPath == null || fileSession == 0L) return
        if (playback.ended) repo.markWatched(shareId, smbPath)
        else {
            val position = playback.currentPosition
            val card = repo.saveResume(share.id, smbPath, position, fileSession)
            if (card != null && playback.hasVideo) capture.save(card)
        }
    }

    fun exitPlayback() {
        // Freeze the frame before navigation detaches the video surface.
        if (filePlayback && !startChoice) {
            playback.pause()
            savePosition()
        }
        onExit()
    }

    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { savePosition() }

    var stoppedForStandby by remember(exo) { mutableStateOf(false) }
    fun stopLivePlayback() {
        if (stoppedForStandby) return
        stoppedForStandby = true
        playback.pause()
        playback.stop()
        onExit()
    }

    if (stopInBackground) {
        LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
            // A paused session must survive the system dream. SCREEN_OFF still stops live streams.
            if (ambient?.sleeping != true) stopLivePlayback()
        }
        val onScreenOff by rememberUpdatedState(::stopLivePlayback)
        DisposableEffect(context, exo) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    if (intent.action == Intent.ACTION_SCREEN_OFF) onScreenOff()
                }
            }
            ContextCompat.registerReceiver(
                context, receiver, IntentFilter(Intent.ACTION_SCREEN_OFF), ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            onDispose { context.unregisterReceiver(receiver) }
        }
    }

    var extendedStart by remember(exo) { mutableStateOf(false) }
    fun smbUrl(path: String): String {
        val server = checkNotNull(share)
        return proxy.urlFor(path, { repo.media.length(server, path) }) { offset ->
            repo.media.stream(server, path, offset)
        }
    }

    var backup by remember(channelId) { mutableStateOf(false) }
    fun playCurrent(conservativeStart: Boolean = false) {
        if (stoppedForStandby) return
        val url = when {
            channel != null -> if (backup) channel.backupUrl else channel.url
            networkMedia != null -> networkMedia.url
            share != null && smbPath != null -> smbUrl(smbPath)
            else -> null
        }
        if (url.isNullOrBlank()) {
            error = appText(R.string.no_source)
            return
        }
        error = ""
        unavailable = false
        if (networkMedia != null) started = false
        reconnects = 0
        attempt++
        if (legacy != null) {
            val from = if (attempt == 1 && state.fileBehavior == FileBehavior.RESUME) resumeAt else 0L
            scope.launch {
                try {
                    val resolved = if (format == "ram") resolveRam(smbPath, url, ::smbUrl) else url
                    if (!stoppedForStandby) legacy.open(Uri.parse(resolved), from, state.preferredAudio, bufferSec)
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = appText(R.string.could_not_start_playback)
                }
            }
            return
        }
        checkNotNull(exo)
        val http: androidx.media3.datasource.DataSource.Factory =
            if (share != null) net.yukh.twinbox.net.LenientHttpDataSource.Factory(UA)
            else DefaultHttpDataSource.Factory().setUserAgent(UA).setAllowCrossProtocolRedirects(true)
        val ds = DefaultDataSource.Factory(context, http)
        val uri = Uri.parse(url).normalizeScheme()
        val path = uri.path.orEmpty()
        val hls = path.endsWith(".m3u8", true) || networkMedia?.mimeType in NetworkMedia.hlsMimeTypes
        extendedStart = hls && isTv && bufferSec > 30 && !conservativeStart
        val media = MediaItem.fromUri(uri)
        runCatching {
            val source = when {
                uri.scheme.equals("rtsp", true) -> RtspMediaSource.Factory()
                    .setForceUseRtpTcp(true)
                    .createMediaSource(media)
                hls -> HlsMediaSource.Factory(ds).createMediaSource(media).let { source ->
                    if (isTv) IptvLiveMediaSource(source, bufferSec, conservativeStart) else source
                }
                else -> ProgressiveMediaSource.Factory(ds).createMediaSource(media)
            }
            if (filePlayback && resumeAt > 0 && attempt == 1 && state.fileBehavior == FileBehavior.RESUME) {
                exo.setMediaSource(source, resumeAt)
            } else {
                exo.setMediaSource(source)
            }
            exo.prepare()
        }.onFailure {
            error = it.message?.takeUnless { networkMedia != null } ?: appText(R.string.could_not_start_playback)
        }
    }

    LaunchedEffect(channel?.id, shareId, smbPath, networkMedia) {
        if (channel == null && networkMedia == null && (share == null || smbPath == null)) {
            error = appText(R.string.file_not_found_on_the_share)
            return@LaunchedEffect
        }
        currentSubs = -1
        if (exo != null) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        }
        playCurrent()
    }

    fun finishFile() {
        if (temporary != null) {
            temporaryStarted = false
            temporary.finish()
        } else savePosition()
        if (stopAtEnd) {
            onExit()
            return
        }
        val next = if (queue != null) queue.peek(1) else neighbors.second.takeIf { repo.state.value.autoNext }
        if (next != null) countdown = next else onExit()
    }

    LaunchedEffect(error, foreground, queueGeneration) {
        if (queue != null && error.isNotBlank() && foreground && !startChoice && !stopAtEnd) {
            delay(1200)
            if (!queue.skipBroken(queueGeneration)) onExit()
        }
    }
    countdown?.let { next ->
        NextEpisode(next.substringAfterLast('/'), foreground, {
            countdown = null
            onExit()
        }) {
            countdown = null
            if (queue != null) {
                if (!queue.advance(queueGeneration, 1)) onExit()
            } else onNext(next)
        }
    }

    var audioRestored by remember(shareId, smbPath) { mutableStateOf(false) }
    LaunchedEffect(tracks, directory, smbPath) {
        if (audioRestored || directory == null) return@LaunchedEffect
        val saved = repo.state.value.seriesAudio?.takeIf { it.directory == directory } ?: return@LaunchedEffect
        val audio = tracks.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audio.size < 2) return@LaunchedEffect
        val index = saved.matchAudio(audio)
        if (index < 0) return@LaunchedEffect
        audioRestored = true
        if (index != currentAudio) {
            if (legacy != null) legacy.pick(audio[index]) else applyTrack(checkNotNull(exo), audio[index])
        }
    }

    if (legacy != null) DisposableEffect(legacy) {
        legacy.listen(
            onStarted = {
                started = true
                if (share != null) fileSession = repo.beginFilePlayback(shareId, smbPath)
            },
            onPlayingChanged = {
                playing = it
                if (!it) savePosition()
            },
            onTracks = { choices, audio, subs, details ->
                tracks = choices
                currentAudio = audio
                currentSubs = subs
                quality = details
            },
            onEnded = ::finishFile,
            onError = { if (!stoppedForStandby) error = appText(R.string.could_not_start_playback) },
        )
        onDispose { legacy.native.setEventListener(null) }
    }

    if (exo != null) DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                // A failed open or a cancelled resume dialog is not a new viewing session.
                if (temporary != null) {
                    if (isPlaying && !startChoice) temporaryStarted = true
                    return
                }
                if (isPlaying && !startChoice && (share != null ||
                        (networkMedia != null && !rtsp && !exo.isCurrentMediaItemLive))) {
                    fileSession = repo.beginFilePlayback(shareId, smbPath)
                }
            }

            override fun onPlayWhenReadyChanged(value: Boolean, reason: Int) {
                playing = value
                if (!value) savePosition()
            }
            override fun onTracksChanged(tracksInfo: androidx.media3.common.Tracks) {
                val list = mutableListOf<TrackChoice>()
                var audioN = 0
                var subsN = 0
                tracksInfo.groups.forEach { g ->
                    val type = g.type
                    if (type != C.TRACK_TYPE_AUDIO && type != C.TRACK_TYPE_TEXT) return@forEach
                    val tg = g.mediaTrackGroup
                    for (i in 0 until tg.length) {
                        val f = tg.getFormat(i)
                        val audio = type == C.TRACK_TYPE_AUDIO
                        if (audio && g.isTrackSelected(i)) currentAudio = audioN
                        val n = if (audio) ++audioN else ++subsN
                        val lang = f.language?.takeUnless { it.equals("und", true) }
                        val label = (if (audio) appText(R.string.audio) else appText(R.string.subtitles)) + (f.label ?: lang ?: appText(R.string.track_1_s, n))
                        val short = lang ?: f.label ?: "№$n"
                        list += TrackChoice(label, short, type, tg, i, f.label.orEmpty(), lang.orEmpty())
                    }
                }
                tracks = list
                quality = streamQuality(exo)
            }
            override fun onVideoSizeChanged(size: VideoSize) {
                videoSize = size
                quality = streamQuality(exo)
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (isTv) {
                    val format = exo.videoFormat
                    Log.i("TwinboxPlayback", "state=$state bufferedMs=${exo.totalBufferedDuration} " +
                        "allocatedBytes=${iptvLoad?.allocator?.totalBytesAllocated} " +
                        "video=${format?.width}x${format?.height} bitrate=${format?.bitrate}")
                }
                if (state == Player.STATE_READY) {
                    if (!started && channel != null && !channel.isAdult()) repo.addRecentChannel(channel)
                    started = true
                    reconnects = 0
                }
                if (state == Player.STATE_READY && startChoice) {
                    if (temporary != null && !playback.canSeek) {
                        startChoice = false
                        playback.play()
                    } else playback.pause()
                }
                if (state == Player.STATE_ENDED && !isTv) {
                    finishFile()
                }
            }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                if (stoppedForStandby) return
                val behind = e.errorCode == androidx.media3.common.PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW
                if (extendedStart && !started && (behind || generateSequence<Throwable>(e) { it.cause }.any {
                        it is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException &&
                            (it.responseCode == 404 || it.responseCode == 410)
                    })) {
                    extendedStart = false
                    scope.launch { playCurrent(conservativeStart = true) }
                    return
                }
                if (isTv && behind) {
                    exo.seekToDefaultPosition()
                    exo.prepare()
                    return
                }
                if (isTv && !backup && !channel?.backupUrl.isNullOrEmpty()) {
                    unavailable = true
                    return
                }
                if (isTv && !started) {
                    unavailable = true
                    return
                }
                if (isTv && reconnects < repo.state.value.reconnectAttempts) {
                    reconnects++
                    scope.launch {
                        delay(1_000L * reconnects)
                        if (stoppedForStandby) return@launch
                        exo.seekToDefaultPosition()
                        exo.prepare()
                    }
                    return
                }
                error = when {
                    isTv -> appText(R.string.stream_interrupted_1_s, e.errorCodeName)
                    else -> appText(R.string.could_not_play_the_file_1, e.errorCodeName)
                }
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }

    LaunchedEffect(exo) {
        while (true) {
            positionMs = playback.currentPosition.coerceAtLeast(0)
            durationMs = if ((networkMedia != null || legacy != null) && !playback.canSeek) C.TIME_UNSET else playback.duration
            delay(500)
        }
    }

    val playerOptionsOpen = jumpOpen || timerOpen || scaleOpen || queueOpen || countdown != null || externalMenu
    var deadline by remember { mutableLongStateOf(repo.sleepDeadlineMs.takeIf { it > SystemClock.elapsedRealtime() } ?: 0L) }
    LaunchedEffect(deadline) {
        if (deadline == 0L) return@LaunchedEffect
        delay((deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0))
        if (repo.sleepDeadlineMs == deadline) {
            repo.sleepDeadlineMs = 0L
            savePosition()
            stopLivePlayback()
        }
    }
    val smbRemote = !phone && filePlayback
    var focusPlayOnOpen by remember(shareId, smbPath) { mutableStateOf(false) }

    fun dismissControls() {
        focusPlayOnOpen = false
        if (barFocused) runCatching { focusRoot.requestFocus() }
        barFocused = false
        overlay = PlayerOverlay.HIDDEN
    }

    fun showControls() {
        if (overlay != PlayerOverlay.PINNED_INFO) overlay = PlayerOverlay.MANUAL
        keyTick++
    }

    fun toggleControls() {
        if (overlay == PlayerOverlay.MANUAL || overlay == PlayerOverlay.PINNED_INFO) dismissControls()
        else showControls()
    }

    fun closeViewModes() {
        if (!phone) returnControl = when {
            jumpOpen -> jumpFocus
            queueOpen -> queueFocus
            timerOpen -> timerFocus
            else -> viewModeFocus
        }
        jumpOpen = false
        queueOpen = false
        timerOpen = false
        scaleOpen = false
        barFocused = false
        overlay = if (phone) PlayerOverlay.HIDDEN else PlayerOverlay.MANUAL
    }

    val controlsVisible = osd && !listOpen && !startChoice && !playerOptionsOpen && error.isBlank()
    // The button is composed only after the hidden menu (or seek bar) opens.
    if (focusPlayOnOpen) {
        LaunchedEffect(controlsVisible) {
            if (controlsVisible) playFocus.requestWhenReady()
            focusPlayOnOpen = false
        }
    }
    val timeout = overlay.timeoutMillis(state.osdSeconds, barFocused, controlsVisible)
        .takeIf { foreground && ambient?.restoring != true }
    LaunchedEffect(channelId, shareId, smbPath, networkMedia, overlay, timeout, keyTick) {
        if (timeout != null) {
            delay(timeout)
            dismissControls()
        }
    }

    // Observe the whole row, including moves between buttons and focus restored after a dialog.
    val controlFocus = Modifier
        .onFocusChanged { barFocused = it.hasFocus }
        .focusGroup()
        .onPreviewKeyEvent { e ->
            if (e.key != Key.DirectionUp || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            runCatching { focusRoot.requestFocus() }
            showControls()
            true
        }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { savePosition() }
            playback.release()
        }
    }

    val order = remember(channels, channel, state.playbackChannelGroup, state.favoriteChannels) {
        channelsInGroup(channels, state.playbackChannelGroup.ifBlank { ALL_CHANNELS }, state.favoriteChannels, state.recentChannels)
            .takeIf { channel in it } ?: channels
    }

    val numbers = if (isTv) remember(order) { net.yukh.twinbox.ui.iptv.remoteNumbers(order) } else null
    var consumedNumberKey by remember { mutableIntStateOf(-1) }
    var digits by remember(channelId, foreground, state.playbackChannelGroup) { mutableStateOf("") }
    var numberLabel by remember(channelId) { mutableStateOf("") }
    LaunchedEffect(channelId, numbers) {
        val number = numbers?.getOrNull(order.indexOfFirst { it.id == channelId }) ?: return@LaunchedEffect
        if (number <= 0) return@LaunchedEffect
        numberLabel = number.toString()
        delay(1800)
        numberLabel = ""
    }
    LaunchedEffect(digits, foreground, order) {
        if (digits.isBlank() || !foreground) return@LaunchedEffect
        delay(1100)
        val target = numberedChannel(order, digits, numbers)
        digits = ""
        if (target != null && target != channel) {
            listOpen = false
            onSwitchChannel(target)
        }
    }

    fun neighbour(delta: Int): TvChannel? {
        if (order.isEmpty()) return null
        val cur = order.indexOf(channel)
        return order[((if (cur < 0) 0 else cur + delta) + order.size) % order.size]
    }

    fun switchChannel(delta: Int) {
        if (!isTv) return
        repo.zapDirection = if (delta < 0) -1 else 1
        neighbour(delta)?.let(onSwitchChannel)
    }

    LaunchedEffect(attempt, stoppedForStandby, isTv && playing) {
        if (attempt == 0 || stoppedForStandby) return@LaunchedEffect
        if (stream) {
            delay(20_000L)
            if (!stoppedForStandby && !started && playback.playWhenReady && error.isBlank()) {
                playback.stop()
                error = appText(R.string.could_not_start_playback)
            }
            return@LaunchedEffect
        }
        if (exo == null || !isTv || !playing) return@LaunchedEffect
        // A slow high-resolution stream can still be building its initial reserve.
        var previousMs = 0L
        repeat(4) {
            delay(20_000L)
            if (started || stoppedForStandby || !playback.playWhenReady || error.isNotBlank()) return@LaunchedEffect
            val currentMs = exo.totalBufferedDuration
            if (currentMs <= previousMs) {
                unavailable = true
                return@LaunchedEffect
            }
            previousMs = currentMs
        }
        if (!stoppedForStandby && !started && error.isBlank()) unavailable = true
    }

    LaunchedEffect(error, unavailable) {
        if (error.isNotBlank() || unavailable) repo.errors.record(
            if (isTv || networkMedia != null) net.yukh.twinbox.data.Problem.LIVE else net.yukh.twinbox.data.Problem.FILE)
    }

    LaunchedEffect(unavailable, listOpen, stoppedForStandby) {
        if (!unavailable || listOpen || stoppedForStandby) return@LaunchedEffect
        playback.stop()
        if (!backup && channel != null && channel.backupUrl.isNotBlank() && channel.url != channel.backupUrl) {
            backup = true
            started = false
            playCurrent()
            return@LaunchedEffect
        }
        val next = neighbour(repo.zapDirection)
        if (next == null || next == channel || skipChain >= minOf(10, order.size - 1)) {
            unavailable = false
            error = appText(R.string.could_not_open_channels)
            return@LaunchedEffect
        }
        delay(2_000)
        if (stoppedForStandby) return@LaunchedEffect
        repo.skipTarget = next.id
        repo.skipChain = skipChain + 1
        onSwitchChannel(next)
    }

    var pendingSkip by remember(exo, smbPath) { mutableStateOf<SkipSteps?>(null) }

    var switchingFile by remember(smbPath) { mutableStateOf(false) }
    fun switchFile(path: String, forward: Boolean) {
        if (switchingFile || startChoice) return
        switchingFile = true
        if (forward && (fileSession != 0L || temporaryStarted)) credits?.onNext(playback.currentPosition, playback.duration)
        pendingSkip = null
        playback.pause()
        savePosition()
        if (queue == null) onNext(path)
        else if (!queue.advance(queueGeneration, if (forward) 1 else -1)) onExit()
    }

    fun step(direction: Int, large: Boolean = false) {
        if (isTv || startChoice || error.isNotBlank() || ((networkMedia != null || legacy != null) && !playback.canSeek)) return
        val series = pendingSkip ?: SkipSteps(playback.currentPosition, large = large,
            normalSec = state.seekStep.coerceIn(5, 60), verticalMinutes = state.bigSeekMinutes.coerceIn(1, 15))
        pendingSkip = series.press(direction, large, playback.duration).takeUnless { it.count == 0 }
        if (!barFocused && overlay != PlayerOverlay.PINNED_INFO) overlay = PlayerOverlay.SEEK
        keyTick++
    }

    fun seekFile(fromMs: Long, targetMs: Long, fast: Boolean = true) {
        if (fileSession != 0L || temporaryStarted) credits?.onSeek(fromMs, targetMs, playback.duration)
        playback.seekTo(targetMs, fast = fast)
    }

    LaunchedEffect(exo, pendingSkip, error) {
        val series = pendingSkip ?: return@LaunchedEffect
        if (error.isBlank()) {
            delay(SkipSteps.DELAY_MS)
            if (pendingSkip != series) return@LaunchedEffect
            val target = series.target(playback.duration)
            // Use the requested timestamp for five-minute jumps, even in sparsely indexed files.
            seekFile(series.startPosition, target, fast = !series.large)
            positionMs = target
        }
        pendingSkip = null
    }

    val choices = remember(tracks, sidecars, external) {
        if (sidecars.isEmpty()) tracks else tracks + TrackChoice(
            appText(R.string.other_subs), external?.substringAfterLast('/')?.take(8) ?: "SRT",
            C.TRACK_TYPE_TEXT, null, Int.MIN_VALUE)
    }
    val visibleSubs = if (external != null) choices.count { it.type == C.TRACK_TYPE_TEXT } - 1 else currentSubs
    fun pickTrack(t: TrackChoice?) {
        if (t?.type == C.TRACK_TYPE_TEXT && t.index == Int.MIN_VALUE) {
            externalMenu = true
            return
        }
        if (t == null || t.type == C.TRACK_TYPE_TEXT) external = null
        if (t?.type == C.TRACK_TYPE_AUDIO && directory != null) {
            audioRestored = true
            val index = tracks.filter { it.type == C.TRACK_TYPE_AUDIO }.indexOf(t)
            if (index >= 0) repo.rememberSeriesAudio(net.yukh.twinbox.data.SeriesAudio(
                directory, t.trackName, t.language, index))
        }
        if (legacy != null) {
            legacy.pick(t)
            return
        }
        checkNotNull(exo)
        if (t == null) {
            exo.trackSelectionParameters = exo.trackSelectionParameters.buildUpon()
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            currentSubs = -1
            return
        }
        applyTrack(exo, t)
        if (t.type == C.TRACK_TYPE_AUDIO) currentAudio = tracks.filter { it.type == C.TRACK_TYPE_AUDIO }.indexOf(t).coerceAtLeast(0)
        if (t.type == C.TRACK_TYPE_TEXT) currentSubs = tracks.filter { it.type == C.TRACK_TYPE_TEXT }.indexOf(t).coerceAtLeast(0)
    }

    fun pausePlayback() {
        playback.pause()
        // The RTSP loader keeps receiving RTP after a local pause.
        if (rtsp) playback.stop()
    }

    fun resumePlayback() {
        initiated = true
        if (rtsp && exo?.playbackState == Player.STATE_IDLE) playCurrent()
        playback.play()
    }

    fun togglePlay() {
        if (playback.playWhenReady) {
            pausePlayback()
        } else {
            if (playback.ended) playback.seekTo(0)
            resumePlayback()
        }
        showControls()
    }

    LaunchedEffect(listOpen, startChoice, error.isBlank(), playerOptionsOpen) {
        when {
            listOpen || startChoice || playerOptionsOpen -> Unit
            error.isNotBlank() -> retryFocus.requestWhenReady()
            else -> {
                val control = returnControl
                if (control == null || !control.requestWhenReady()) focusRoot.requestWhenReady()
                returnControl = null
            }
        }
    }

    BackHandler {
        when {
            playerOptionsOpen -> closeViewModes()
            pendingSkip != null -> pendingSkip = null
            listOpen -> listOpen = false
            osd && !startChoice && error.isBlank() -> dismissControls()
            else -> exitPlayback()
        }
    }

    val awake = keepPresentationAwake(foreground, phone || initiated,
        playing && !startChoice && !stoppedForStandby && error.isEmpty() && !playback.ended)
    PlayerViewport(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focusRoot)
            .wakeFocus().onFocusChanged { rootFocused = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (isTv && !phone && !playerOptionsOpen && !startChoice && foreground) {
                    val code = e.nativeKeyEvent.keyCode
                    if (code == consumedNumberKey) {
                        if (e.type == KeyEventType.KeyUp) consumedNumberKey = -1
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) consumedNumberKey = -1
                        else return@onPreviewKeyEvent true
                    }
                    val digit = when (code) {
                        in android.view.KeyEvent.KEYCODE_0..android.view.KeyEvent.KEYCODE_9 -> code - android.view.KeyEvent.KEYCODE_0
                        in android.view.KeyEvent.KEYCODE_NUMPAD_0..android.view.KeyEvent.KEYCODE_NUMPAD_9 -> code - android.view.KeyEvent.KEYCODE_NUMPAD_0
                        else -> -1
                    }
                    if (digit >= 0) {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0)
                            digits = (digits + digit).takeLast(5)
                        return@onPreviewKeyEvent true
                    }
                    if (digits.isNotEmpty() && e.type == KeyEventType.KeyDown) {
                        val target = numberedChannel(order, digits, numbers)
                        digits = ""
                        if (e.key == Key.Back) {
                            consumedNumberKey = code
                            return@onPreviewKeyEvent true
                        }
                        if (e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter) {
                            consumedNumberKey = code
                            if (target != null && target != channel) { listOpen = false; onSwitchChannel(target) }
                            return@onPreviewKeyEvent true
                        }
                    }
                }
                // Compose тратит BACK на увод фокуса с кнопки меню, и BackHandler его не видит.
                if (e.key == Key.Back && (barFocused || backEaten || playerOptionsOpen)) {
                    if (e.type == KeyEventType.KeyDown) {
                        backEaten = true
                        if (playerOptionsOpen) {
                            closeViewModes()
                        } else {
                            dismissControls()
                        }
                    } else if (e.type == KeyEventType.KeyUp) {
                        backEaten = false
                    }
                    return@onPreviewKeyEvent true
                }
                if (playerOptionsOpen) return@onPreviewKeyEvent false
                if (e.type == KeyEventType.KeyDown) {
                    keyTick++
                    val media = !startChoice && when (e.key) {
                        Key.MediaPlayPause -> { if (e.nativeKeyEvent.repeatCount == 0) togglePlay(); true }
                        Key.MediaPlay -> { resumePlayback(); showControls(); true }
                        Key.MediaPause -> { pausePlayback(); showControls(); true }
                        Key.MediaStop -> { exitPlayback(); true }
                        Key.MediaFastForward -> { step(1); true }
                        Key.MediaRewind -> { step(-1); true }
                        else -> false
                    }
                    if (media) return@onPreviewKeyEvent true
                }
                val ok = e.key == Key.DirectionCenter || e.key == Key.Enter || e.key == Key.NumPadEnter
                if (ok && okHeld) {
                    if (e.type == KeyEventType.KeyUp) okHeld = false
                    return@onPreviewKeyEvent true
                }
                if (!rootFocused) return@onPreviewKeyEvent false
                if (ok) {
                    if (smbRemote && !startChoice && error.isBlank() && !listOpen) {
                        if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) {
                            // Consume this press through KeyUp, even if focus moves to the button.
                            okHeld = true
                            if (focusPlayOnOpen) {
                                // A second OK can arrive before Compose attaches the button.
                                togglePlay()
                            } else {
                                showControls()
                                focusPlayOnOpen = true
                            }
                        }
                    } else if (isTv && e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount > 0) {
                        okHeld = true
                        listOpen = true
                    } else if (e.type == KeyEventType.KeyUp) {
                        when {
                            isTv && !playing -> togglePlay()
                            else -> toggleControls()
                        }
                    }
                    return@onPreviewKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                // Удержание стрелки на канале — автоповтор, и каналы пролетали бы пачкой.
                if (isTv && e.nativeKeyEvent.repeatCount > 0) return@onPreviewKeyEvent true
                if (e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_LAST_CHANNEL && previousChannel != null) {
                    onSwitchChannel(previousChannel)
                    return@onPreviewKeyEvent true
                }
                when (e.key) {
                    Key.DirectionLeft -> { if (isTv) switchChannel(-1) else step(-1); true }
                    Key.DirectionRight -> { if (isTv) switchChannel(+1) else step(1); true }
                    Key.DirectionUp -> {
                        if (isTv) showControls() else step(1, large = true)
                        true
                    }
                    Key.Menu -> {
                        if (isTv) listOpen = true else toggleControls()
                        true
                    }
                    Key.DirectionDown -> {
                        when {
                            !isTv && overlay != PlayerOverlay.MANUAL -> step(-1, large = true)
                            controlsVisible -> {
                                showControls()
                                runCatching { playFocus.requestFocus() }
                            }
                            else -> showControls()
                        }
                        true
                    }
                    Key.PageUp, Key.ChannelUp -> { switchChannel(+1); true }
                    Key.PageDown, Key.ChannelDown -> { switchChannel(-1); true }
                    Key.Spacebar -> { togglePlay(); true }
                    else -> false
                }
            }
            .focusable(),
    ) {
        if (legacy != null) LegacySurface(legacy, awake, state.videoViewMode, capture)
        else VideoSurface(checkNotNull(exo), awake, videoSize, state.videoViewMode, state.subtitlePercent, state.subtitleColor, capture, iptv = isTv)
        if (externalMenu) SubtitleFileDialog(sidecars, external, { externalMenu = false }) { path ->
            pickTrack(null)
            external = path
            externalMenu = false
        }
        if (share != null) external?.let { path ->
            ExternalCaptions(repo, share, path, playback, subOffset, state.subtitlePercent, controlsVisible) {
                external = null
            }
        }
        // Жесты по видео (под OSD): тап — показать/скрыть, двойной — выход.
        // На телефоне в эфире: долгий тап — список, горизонтальный свайп — канал±.
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(listOpen, startChoice, error, isTv, phone, playerOptionsOpen) {
                    if (listOpen || startChoice || playerOptionsOpen || error.isNotBlank()) return@pointerInput
                    detectTapGestures(
                        onDoubleTap = {
                            exitPlayback()
                        },
                        onLongPress = {
                            if (phone && isTv) {
                                showControls()
                                listOpen = true
                            }
                        },
                        onTap = {
                            if (phone && overlay != PlayerOverlay.HIDDEN) dismissControls() else toggleControls()
                        },
                    )
                }
                .pointerInput(listOpen, startChoice, error, isTv, phone, playerOptionsOpen) {
                    if (!phone || !isTv || listOpen || startChoice || playerOptionsOpen || error.isNotBlank()) return@pointerInput
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragEnd = {
                            when {
                                total < -80f -> switchChannel(+1)
                                total > 80f -> switchChannel(-1)
                            }
                            total = 0f
                        },
                        onHorizontalDrag = { _, dx -> total += dx },
                    )
                },
        )
        if (error.isNotBlank()) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(error, color = TextMain, fontSize = 20.sp, modifier = Modifier.padding(40.dp))
                    PillButton(appText(R.string.retry), { playCurrent() }, focusRequester = retryFocus)
                }
            }
        }
        if (unavailable && !listOpen) {
            Box(Modifier.fillMaxSize().background(Color(0x99000000)), contentAlignment = Alignment.Center) {
                Text(appText(R.string.channel_unavailable_switching_to_the_next), color = TextMain, fontSize = 20.sp, modifier = Modifier.padding(40.dp))
            }
        }

        if (!phone && isTv && controlsVisible) {
            LiveControls(
                playing, playFocus, viewModeFocus, timerFocus,
                tracks, currentAudio, currentSubs, previousChannel,
                favorite = channel?.name in state.favoriteChannels,
                toggleFavorite = channel?.let { current -> { repo.toggleFavoriteChannel(current.name) } },
                togglePlay = ::togglePlay, pickTrack = ::pickTrack, onSwitchChannel = onSwitchChannel,
                openScale = { scaleOpen = true }, openTimer = { timerOpen = true },
                controlFocus = controlFocus,
            )
        }

        if (startChoice && !isTv) {
            ResumeDialog(
                title = networkMedia?.title ?: smbPath?.substringAfterLast('/').orEmpty(),
                positionMs = resumeAt,
                durationMs = durationMs,
                onResume = {
                    startChoice = false
                    playback.seekTo(resumeAt)
                    playback.play()
                    overlay = PlayerOverlay.STARTUP
                },
                onRestart = {
                    startChoice = false
                    if (temporary != null) temporary.restart() else repo.clearResume(shareId, smbPath)
                    playback.seekTo(0)
                    playback.play()
                    overlay = PlayerOverlay.STARTUP
                },
            )
        }

        if (controlsVisible) {
            val displayedQuality = if (exo != null && state.showStreamInfo && !stoppedForStandby && (phone || !isTv || playing)) {
                var details by remember(exo) { mutableStateOf(streamDetails(exo)) }
                LaunchedEffect(exo) {
                    while (true) {
                        delay(1_000)
                        details = streamDetails(exo)
                    }
                }
                details
            } else quality
            val shownPosition = pendingSkip?.target(durationMs) ?: positionMs
            val endsAt = if (filePlayback && durationMs > shownPosition && shownPosition >= 0) {
                val end = System.currentTimeMillis() + ((durationMs - shownPosition) / speed.toDouble()).toLong()
                appText(R.string.ends_at, android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(end)))
            } else ""
            val program = channel?.let { epg.now(net.yukh.twinbox.iptv.M3u.epgKeys(it)) }
            val epgLine = program?.let { "${it.start.hhmm()}–${it.stop.hhmm()}  ${it.title}" }.orEmpty()
            val previousFile = (if (queue != null) queue.peek(-1) else neighbors.first)?.let { path -> { switchFile(path, forward = false) } }
            val nextFile = (if (queue != null) queue.peek(1) else neighbors.second)?.let { path -> { switchFile(path, forward = true) } }
            if (phone) {
                PhonePlayerChrome(
                    title = when {
                        channel != null -> listOfNotNull(channel.number?.let { "$it" }, channel.name).joinToString("  ")
                        else -> networkMedia?.title ?: smbPath?.substringAfterLast('/').orEmpty()
                    },
                    subtitle = when {
                        channel != null -> epgLine
                        else -> endsAt.ifBlank { share?.name.orEmpty() }
                    },
                    logoUrl = channel?.logo.orEmpty(),
                    quality = displayedQuality,
                    playing = playing,
                    isLive = isTv,
                    positionMs = shownPosition,
                    durationMs = durationMs,
                    tracks = choices,
                    currentAudio = currentAudio,
                    currentSubs = visibleSubs,
                    onBack = {
                        exitPlayback()
                    },
                    onPlayPause = ::togglePlay,
                    onPreviousFile = previousFile,
                    onNextFile = nextFile,
                    onQueue = queue?.let { { queueOpen = true } },
                    onRewind = { step(-1) },
                    onForward = { step(1) },
                    onStop = {
                        exitPlayback()
                    },
                    onJump = if (!isTv && durationMs > 0 && playback.canSeek) ({ jumpOpen = true }) else null,
                    onSeek = { ms ->
                        pendingSkip = null
                        seekFile(playback.currentPosition, ms)
                        showControls()
                    },
                    onLastChannel = previousChannel?.let { previous -> { onSwitchChannel(previous) } },
                    onPrevChannel = { switchChannel(-1) },
                    onNextChannel = { switchChannel(+1) },
                    onChannelList = { listOpen = true },
                    infoEnabled = state.showStreamInfo,
                    onStreamInfo = {
                        val enabled = !state.showStreamInfo
                        repo.setStreamInfo(enabled)
                        overlay = if (enabled) PlayerOverlay.PINNED_INFO else PlayerOverlay.MANUAL
                        keyTick++
                    },
                    favorite = channel?.name in state.favoriteChannels,
                    onToggleFavorite = channel?.let { current -> { repo.toggleFavoriteChannel(current.name) } },
                    onViewMode = { scaleOpen = true },
                    onTimer = { timerOpen = true },
                    onPickTrack = ::pickTrack,
                )
            } else {
                PlayerOsd(
                    channel = channel,
                    share = share,
                    smbPath = smbPath,
                    networkTitle = networkMedia?.title,
                    playing = playing,
                    epgText = epgLine,
                    epgDesc = program?.desc.orEmpty(),
                    quality = listOf(endsAt, displayedQuality.takeIf { isTv || state.showStreamInfo }.orEmpty())
                        .filter { it.isNotBlank() }.joinToString(" · "),
                )
                if (!isTv) {
                    FileControls(
                        menu = overlay != PlayerOverlay.SEEK,
                        playing = playing,
                        positionMs = shownPosition,
                        durationMs = durationMs,
                        tracks = choices,
                        currentAudio = currentAudio,
                        currentSubs = visibleSubs,
                        playFocus = playFocus,
                        queueFocus = queueFocus,
                        jumpFocus = jumpFocus,
                        onJump = if (durationMs > 0 && playback.canSeek) ({ jumpOpen = true }) else null,
                        timerFocus = timerFocus,
                        viewModeFocus = viewModeFocus,
                        onPreviousFile = previousFile,
                        onNextFile = nextFile,
                        onQueue = queue?.let { { queueOpen = true } },
                        onRewind = { step(-1) },
                        onPlayPause = ::togglePlay,
                        onStop = ::exitPlayback,
                        onForward = { step(1) },
                        onPickTrack = ::pickTrack,
                        onViewMode = { scaleOpen = true },
                        onTimer = { timerOpen = true },
                        modifier = Modifier.align(Alignment.BottomCenter).then(controlFocus),
                    )
                }
            }
        }

        if (exo != null && isTv && playing && iptvLoad != null && !stoppedForStandby && !unavailable &&
            !listOpen && !playerOptionsOpen && error.isBlank()) {
            LiveBufferIndicator(exo, iptvLoad, started, bufferSec, phone)
        }

        if (exo != null && isTv && !playing && !stoppedForStandby && !unavailable && !listOpen &&
            !playerOptionsOpen && error.isBlank()) {
            LivePauseIndicator(exo, phone)
        }

        if (!phone && !isTv && !playing && !osd && !startChoice && error.isBlank()) {
            Text(
                "❚❚",
                fontSize = 24.sp,
                color = Accent,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .tvSafeAreaPadding()
                    .background(Color(0x99000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
            )
        }

        val optionsActions: @Composable () -> Unit = {
            if (phone) PlayerOptionsBack(::closeViewModes)
        }
        if (jumpOpen) JumpDialog(durationMs, ::closeViewModes) { ms ->
            pendingSkip = null
            seekFile(playback.currentPosition, ms, fast = false)
            closeViewModes()
        }
        if (queueOpen && queue != null) QueueDialog(queue, ::closeViewModes)
        if (timerOpen) {
            Box(Modifier.fillMaxSize().tvSafeAreaPadding()) {
                val remaining = ((deadline - SystemClock.elapsedRealtime() + 59_999) / 60_000).coerceAtLeast(0)
                val title = appText(R.string.sleep_timer) + if (remaining > 0) " · " + appText(R.string.timer_left, remaining) else ""
                ChoiceScreen(title, listOfNotNull(0, (-1).takeIf { filePlayback }, 15, 30, 60, 90, 120), if (stopAtEnd) -1 else 0,
                    label = { when (it) { -1 -> appText(R.string.stop_at_end); 0 -> appText(R.string.off); else -> appText(R.string.timer_minutes, it) } },
                    showSelection = false, actions = optionsActions,
                ) { minutes ->
                    stopAtEnd = minutes == -1
                    deadline = if (minutes <= 0) 0L else SystemClock.elapsedRealtime() + minutes * 60_000L
                    repo.sleepDeadlineMs = deadline
                    closeViewModes()
                }
            }
        }
        if (scaleOpen) {
            Box(Modifier.fillMaxSize().tvSafeAreaPadding()) {
                VideoViewModeScreen(state.videoViewMode, actions = optionsActions) { mode ->
                    repo.setVideoViewMode(mode)
                    closeViewModes()
                }
            }
        }

        if (digits.isNotEmpty() || numberLabel.isNotEmpty()) Box(Modifier.fillMaxSize().tvSafeAreaPadding(), contentAlignment = Alignment.TopEnd) {
            Text(digits.ifEmpty { numberLabel }, color = Color.White, fontSize = 26.sp,
                modifier = Modifier.padding(20.dp).background(Color(0xDA101010)).padding(12.dp))
        }
        if (listOpen && isTv) {
            ChannelListOverlay(
                channels = order,
                remoteNumbers = numbers,
                selectedIndex = order.indexOf(channel),
                epgNow = { ch -> epg.now(net.yukh.twinbox.iptv.M3u.epgKeys(ch))?.title.orEmpty() },
                onPick = { ch -> listOpen = false; onSwitchChannel(ch) },
                onClose = { listOpen = false },
            )
        }
    }
}

/** Дорожка для ручного выбора: аудио или субтитры (их кнопками на пульте не найти). */
data class TrackChoice(
    val label: String,
    /** короткая подпись для кнопки: «ru», «eng», «выкл» */
    val short: String,
    val type: Int,
    val group: androidx.media3.common.TrackGroup?,
    val index: Int,
    val trackName: String = "",
    val language: String = "",
)

private fun applyTrack(exo: ExoPlayer, choice: TrackChoice) {
    exo.trackSelectionParameters = exo.trackSelectionParameters
        .buildUpon()
        .setTrackTypeDisabled(choice.type, false)
        .setOverrideForType(
            androidx.media3.common.TrackSelectionOverride(checkNotNull(choice.group), listOf(choice.index)),
        )
        .build()
}

internal fun numberedChannel(
    order: List<TvChannel>, digits: String,
    numbers: IntArray? = net.yukh.twinbox.ui.iptv.remoteNumbers(order),
): TvChannel? {
    val number = digits.toIntOrNull()?.takeIf { it > 0 } ?: return null
    return order.getOrNull(numbers?.indexOf(number) ?: -1)?.takeUnless { it.isAdult() }
}

internal fun qualityClass(w: Int, h: Int) = when {
    w >= 3000 || h >= 2000 -> "4K"
    w >= 1900 || h >= 1000 -> "Full HD"
    w >= 1200 || h >= 700 -> "HD"
    else -> "SD"
}

private fun streamDetails(exo: ExoPlayer): String {
    val codec = when (val mime = exo.videoFormat?.sampleMimeType ?: exo.audioFormat?.sampleMimeType) {
        "video/avc" -> "H.264"
        "video/hevc" -> "H.265"
        else -> mime?.substringAfter('/')?.uppercase()
    }
    val buffered = appText(R.string.buffered_time, exo.totalBufferedDuration.coerceAtLeast(0) / 1000.0)
    return listOfNotNull(streamQuality(exo).ifBlank { null }, codec, buffered).joinToString(" · ")
}

private fun streamQuality(exo: ExoPlayer): String {
    val f = exo.videoFormat ?: return ""
    if (f.width <= 0 || f.height <= 0) return ""
    val parts = mutableListOf("${f.width}×${f.height}", qualityClass(f.width, f.height))
    if (f.frameRate > 0) parts += appText(R.string.label_1_s_fps, f.frameRate.roundToInt())
    if (f.bitrate > 0) parts += appText(R.string.label_1_1f_mbps, f.bitrate / 1e6)
    return parts.joinToString(" · ")
}

// Keep the overlay composition separate from player setup and remote key handling.
@Composable
private fun PlayerViewport(modifier: Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier, content = content)
}

internal fun bufferPercent(bufferedMs: Long, thresholdMs: Int): Int? {
    if (thresholdMs <= 0 || bufferedMs >= thresholdMs) return null
    return (bufferedMs.coerceAtLeast(0) * 100 / thresholdMs).toInt()
}

internal fun lowBufferPercent(bufferedMs: Long, bufferSec: Int): Int? {
    val capacityMs = bufferSec * 1000
    return if (bufferedMs < capacityMs / 10) bufferPercent(bufferedMs, capacityMs) else null
}

@Composable
private fun BoxScope.LiveBufferIndicator(
    exo: ExoPlayer, load: IptvStartup, started: Boolean, bufferSec: Int, phone: Boolean,
) {
    var state by remember(exo) { mutableIntStateOf(exo.playbackState) }
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) { state = playbackState }
        }
        exo.addListener(listener)
        state = exo.playbackState
        onDispose { exo.removeListener(listener) }
    }
    val running = state == Player.STATE_READY
    if (!running && state != Player.STATE_BUFFERING) return
    // Observation only. A low reserve must never force a pause or a seek.
    fun progress(): Int? {
        val ms = exo.totalBufferedDuration
        return when {
            running -> lowBufferPercent(ms, bufferSec)
            !started -> bufferPercent(ms, load.startupMs)
            else -> bufferPercent(ms, minOf(bufferSec, 5) * 1000) ?: lowBufferPercent(ms, bufferSec)
        }
    }
    var percent by remember(exo, state, started) { mutableStateOf(progress()) }
    LaunchedEffect(exo, state, started) {
        while (true) {
            percent = progress()
            delay(if (running) 400L else 150L)
        }
    }
    val value = percent ?: return
    val position = if (running && !phone) Modifier.align(Alignment.TopCenter).tvSafeAreaPadding().padding(top = 12.dp)
        else Modifier.align(Alignment.Center)
    Row(
        position.background(Color(0xDF0B0E12), RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CircularProgressIndicator(Modifier.size(if (phone) 17.dp else 20.dp), color = Accent, strokeWidth = 2.dp)
        Text(appText(R.string.iptv_buffering) + "  $value%", color = TextMain, fontSize = if (phone) 12.sp else 14.sp)
    }
}

@Composable
private fun BoxScope.LivePauseIndicator(exo: ExoPlayer, phone: Boolean) {
    // Pause keeps the prepared source loading. Show only media actually queued in RAM.
    var bufferedMs by remember(exo) { mutableLongStateOf(exo.totalBufferedDuration) }
    LaunchedEffect(exo) {
        while (true) {
            delay(500)
            bufferedMs = exo.totalBufferedDuration
        }
    }
    Text(
        appText(R.string.paused) + "  ·  " +
            appText(R.string.buffered_time, bufferedMs.coerceAtLeast(0) / 1000.0),
        color = TextMain,
        fontSize = if (phone) 15.sp else 19.sp,
        modifier = Modifier.align(Alignment.Center)
            .background(Color(0xDF0B0E12), RoundedCornerShape(10.dp))
            .padding(horizontal = 16.dp, vertical = 10.dp),
    )
}

@Composable
private fun BoxScope.LiveControls(
    playing: Boolean,
    playFocus: FocusRequester,
    viewModeFocus: FocusRequester,
    timerFocus: FocusRequester,
    tracks: List<TrackChoice>,
    currentAudio: Int,
    currentSubs: Int,
    previousChannel: TvChannel?,
    favorite: Boolean,
    toggleFavorite: (() -> Unit)?,
    togglePlay: () -> Unit,
    pickTrack: (TrackChoice?) -> Unit,
    onSwitchChannel: (TvChannel) -> Unit,
    openScale: () -> Unit,
    openTimer: () -> Unit,
    controlFocus: Modifier,
) {
    Row(
        Modifier
            .align(Alignment.BottomEnd)
            .tvSafeAreaPadding()
            .horizontalScroll(rememberScrollState())
            .then(controlFocus),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PillButton(
            appText(if (playing) R.string.pause else R.string.play),
            togglePlay,
            modifier = Modifier.width(100.dp),
            focusRequester = playFocus,
        )
        PillButton(
            appText(R.string.video_view_mode),
            openScale,
            focusRequester = viewModeFocus,
        )
        toggleFavorite?.let {
            PillButton(
                appText(if (favorite) R.string.remove_from_favorites else R.string.add_to_favorites),
                toggleFavorite,
            )
        }
        PillButton(appText(R.string.sleep_timer), openTimer, focusRequester = timerFocus)
        previousChannel?.let { previous ->
            PillButton(appText(R.string.previous_channel), { onSwitchChannel(previous) })
        }
        if (tracks.count { it.type == C.TRACK_TYPE_AUDIO } > 1) {
            TrackSwitchBar(tracks, currentAudio, currentSubs, null, pickTrack, subtitles = false)
        }
    }
}


private fun createPlayer(
    context: android.content.Context,
    preferredAudio: String,
    iptvLoad: IptvStartup?,
    network: Boolean,
    rtsp: Boolean,
    buffer: Int,
    startChoice: Boolean,
    audioOffsetUs: Long,
    subOffsetUs: Long,
): ExoPlayer {
    val isTv = iptvLoad != null
    // IPTV uses the shared measured bandwidth estimate across channel switches.
    // Размер экрана поток не ограничивает: ТВ с 4K-панелью сообщает Android режим 1920×1080.
    val selector = DefaultTrackSelector(
        context,
        AdaptiveTrackSelection.Factory(
            2_000,
            AdaptiveTrackSelection.DEFAULT_MAX_DURATION_FOR_QUALITY_DECREASE_MS,
            AdaptiveTrackSelection.DEFAULT_MIN_DURATION_TO_RETAIN_AFTER_DISCARD_MS,
            AdaptiveTrackSelection.DEFAULT_BANDWIDTH_FRACTION,
        ),
    ).apply {
        val params = buildUponParameters().clearViewportSizeConstraints()
        if (preferredAudio.isNotBlank()) params.setPreferredAudioLanguage(preferredAudio)
        setParameters(params)
    }
    val renderers = if (audioOffsetUs == 0L && subOffsetUs == 0L) DefaultRenderersFactory(context)
        else SyncRenderers(context, audioOffsetUs, subOffsetUs)
    return ExoPlayer.Builder(context, renderers.setEnableDecoderFallback(true))
        .setTrackSelector(selector)
        .setBandwidthMeter(
            if (isTv) DefaultBandwidthMeter.getSingletonInstance(context)
            else DefaultBandwidthMeter.Builder(context).setInitialBitrateEstimate(100_000_000L).build(),
        )
        .setLoadControl(
            iptvLoad ?: DefaultLoadControl.Builder()
                .setBufferDurationsMs(
                    if (network) 5_000 else DefaultLoadControl.DEFAULT_MIN_BUFFER_MS.coerceAtLeast(buffer),
                    if (network) 12_000 else DefaultLoadControl.DEFAULT_MAX_BUFFER_MS.coerceAtLeast(buffer * 2),
                    if (rtsp) 500 else buffer,
                    if (rtsp) 1_000 else buffer,
                )
                .apply { if (network) setTargetBufferBytes(8 * 1024 * 1024) }
                .build(),
        )
        .build().apply {
            videoScalingMode = C.VIDEO_SCALING_MODE_SCALE_TO_FIT
            playWhenReady = !startChoice
        }
}
