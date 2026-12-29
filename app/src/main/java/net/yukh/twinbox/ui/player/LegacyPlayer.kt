package net.yukh.twinbox.ui.player

import android.content.Context
import android.net.Uri
import android.view.ViewGroup
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.VideoViewMode
import net.yukh.twinbox.ui.common.tvSafeAreaPadding
import org.videolan.libvlc.LibVLC
import org.videolan.libvlc.Media
import org.videolan.libvlc.MediaPlayer
import org.videolan.libvlc.MediaPlayer.Event
import org.videolan.libvlc.util.VLCVideoLayout
import java.util.concurrent.Executors

/** One instance per legacy file. No native player is initialized on the IPTV or Media3 path. */
internal class LegacyPlayer(context: Context, autoPlay: Boolean, format: String, private val audioOffsetUs: Long = 0,
    private val subOffsetUs: Long = 0, private val speed: Float = 1f) : FilePlayback {
    private val windowsVideo = format == "wmv" || format == "asf"
    private val app = context.applicationContext
    private var deferFonts = true
    private fun engine() = LibVLC(app, arrayListOf(
        "--no-video-title-show", "--no-sub-autodetect-file", "--no-metadata-network-access",
    ).apply {
        // Skip scanning fonts before the first frame on slow devices. Enable them when subtitles are selected.
        if (deferFonts) add("--text-renderer=none")
    })
    private var lib = engine()
    private fun player() = MediaPlayer(lib).apply {
        // Decode AC-3 locally. Many phones and older TVs have no digital passthrough sink.
        setAudioDigitalOutputEnabled(false)
    }
    internal var native = player()
        private set
    private var view: VLCVideoLayout? = null
    private var listener: MediaPlayer.EventListener? = null
    private var reopen: (() -> Unit)? = null
    private var restoreTracks: Pair<Int, Int>? = null

    fun attach(layout: VLCVideoLayout) {
        view = layout
        native.attachViews(layout, null, true, false)
    }

    private var loaded = false
    private var started = false
    private var initialTime = 0L
    private var subtitlesEnabled = false
    override var playWhenReady = autoPlay
        private set
    override var ended = false
        private set
    override val currentPosition get() = if (started) native.time.coerceAtLeast(0) else initialTime
    override val duration get() = native.length.takeIf { it > 0 } ?: C.TIME_UNSET
    override val canSeek get() = loaded && native.isSeekable
    override val hasVideo get() = native.videoTrack >= 0

    fun listen(
        onStarted: () -> Unit,
        onPlayingChanged: (Boolean) -> Unit,
        onTracks: (List<TrackChoice>, Int, Int, String) -> Unit,
        onEnded: () -> Unit,
        onError: () -> Unit,
    ) {
        listener = MediaPlayer.EventListener { event ->
            when (event.type) {
                Event.Playing -> {
                    if (audioOffsetUs != 0L) native.setAudioDelay(audioOffsetUs)
                    if (subOffsetUs != 0L) native.setSpuDelay(subOffsetUs)
                    if (speed != 1f && native.rate != speed) native.setRate(speed)
                    if (!started) {
                        started = true
                        if (initialTime > 0) native.setTime(initialTime, false)
                        if (restoreTracks == null) onStarted()
                        restoreTracks?.let { (audio, sub) ->
                            restoreTracks = null
                            if (audio >= 0) native.setAudioTrack(audio)
                            native.setSpuTrack(sub)
                        }
                    }
                    if (!playWhenReady) native.pause()
                    onPlayingChanged(playWhenReady)
                }
                Event.Paused -> onPlayingChanged(false)
                Event.EndReached -> {
                    ended = true
                    onEnded()
                }
                Event.EncounteredError -> onError()
            }
            when (event.type) {
                Event.Playing, Event.Vout, Event.ESAdded, Event.ESSelected, Event.ESDeleted -> {
                    if (!subtitlesEnabled && native.spuTrack >= 0) native.setSpuTrack(-1)
                    val audio = choices(native.audioTracks, C.TRACK_TYPE_AUDIO)
                    val subs = choices(native.spuTracks, C.TRACK_TYPE_TEXT)
                    onTracks(audio + subs, audio.indexOfFirst { it.index == native.audioTrack }.coerceAtLeast(0),
                        subs.indexOfFirst { it.index == native.spuTrack }, details())
                }
            }
        }
        native.setEventListener(listener)
    }

    fun open(uri: Uri, resumeMs: Long, language: String, bufferSec: Int) {
        ended = false
        started = false
        if (deferFonts) reopen = { open(uri, currentPosition, language, bufferSec) }
        subtitlesEnabled = restoreTracks != null
        if (resumeMs > 0 || restoreTracks != null) initialTime = resumeMs
        val media = Media(lib, uri)
        try {
            media.addOption(":network-caching=${bufferSec * 1000}")
            // The default ASF reader can stall at time zero on indexed WMV3 files over HTTP ranges.
            if (windowsVideo) media.addOption(":demux=avformat")
            media.setHWDecoderEnabled(true, false)
            if (language.isNotBlank()) media.addOption(":audio-language=$language")
            native.media = media
        } finally {
            media.release()
        }
        loaded = true
        if (playWhenReady || restoreTracks != null) native.play()
    }

    override fun play() {
        playWhenReady = true
        if (loaded) native.play()
    }

    override fun pause() {
        if (!playWhenReady) return
        playWhenReady = false
        if (started) native.pause()
    }

    override fun stop() {
        playWhenReady = false
        if (loaded) native.stop()
    }

    override fun seekTo(ms: Long, fast: Boolean) {
        if (!started) initialTime = ms else if (canSeek) native.setTime(ms, fast)
    }

    private fun choices(items: Array<MediaPlayer.TrackDescription>?, type: Int) =
        items.orEmpty().filter { it.id >= 0 }.mapIndexed { i, track ->
            val prefix = appText(if (type == C.TRACK_TYPE_AUDIO) R.string.audio else R.string.subtitles)
            val label = track.name?.takeIf { it.isNotBlank() } ?: appText(R.string.track_1_s, i + 1)
            TrackChoice(prefix + label, label.takeIf { it.length <= 6 } ?: "№${i + 1}", type, null, track.id, label)
        }

    fun pick(track: TrackChoice?) {
        if (track?.type == C.TRACK_TYPE_AUDIO) native.setAudioTrack(track.index)
        else if (track != null && deferFonts) {
            // VLC selects its text renderer at engine creation. Reopen only for an explicit
            // subtitle request, keeping the same file session, view, audio and play/pause state.
            val layout = view ?: return
            val load = reopen ?: return
            val scale = native.videoScale
            initialTime = currentPosition
            started = false
            restoreTracks = native.audioTrack to track.index
            closeEngine(native, lib)
            deferFonts = false
            reopen = null
            lib = engine()
            native = player()
            native.setEventListener(listener)
            attach(layout)
            native.videoScale = scale
            load()
        } else {
            restoreTracks = restoreTracks?.let { it.first to (track?.index ?: -1) }
            subtitlesEnabled = track != null
            native.setSpuTrack(track?.index ?: -1)
        }
    }

    fun details(): String {
        val video = native.currentVideoTrack ?: return ""
        val fps = if (video.frameRateDen > 0) video.frameRateNum / video.frameRateDen else 0
        return listOfNotNull("${video.width}×${video.height}", qualityClass(video.width, video.height),
            video.codec?.trim()?.uppercase(), if (fps > 0) appText(R.string.label_1_s_fps, fps) else null,
            if (video.bitrate > 0) appText(R.string.label_1_1f_mbps, video.bitrate / 1e6) else null).joinToString(" · ")
    }

    override fun release() {
        view = null
        listener = null
        reopen = null
        closeEngine(native, lib)
    }

    private fun closeEngine(native: MediaPlayer, lib: LibVLC) {
        native.setEventListener(null)
        native.detachViews()
        // Closing a network input can block while a read completes. Never block the UI on it.
        cleanup.execute {
            native.stop()
            native.release()
            lib.release()
        }
    }

    private companion object {
        val cleanup = Executors.newSingleThreadExecutor()
    }
}

@Composable
internal fun LegacySurface(player: LegacyPlayer, playing: Boolean, mode: VideoViewMode, capture: ResumePreview) {
    val frame = if (mode == VideoViewMode.STRETCH) Modifier else Modifier.tvSafeAreaPadding()
    AndroidView(
        factory = { context ->
            VLCVideoLayout(context).apply {
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                player.attach(this)
                capture.surface = findViewById(org.videolan.R.id.surface_video)
            }
        },
        modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).then(frame),
        update = {
            it.keepScreenOn = playing
            val scale = when (mode) {
                VideoViewMode.FIT -> MediaPlayer.ScaleType.SURFACE_BEST_FIT
                VideoViewMode.STRETCH -> MediaPlayer.ScaleType.SURFACE_FILL
                VideoViewMode.ORIGINAL -> MediaPlayer.ScaleType.SURFACE_ORIGINAL
            }
            if (player.native.videoScale != scale) player.native.videoScale = scale
        },
    )
}
