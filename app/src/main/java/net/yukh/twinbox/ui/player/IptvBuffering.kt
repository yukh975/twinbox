package net.yukh.twinbox.ui.player

import android.os.SystemClock
import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.ExoTrackSelection

/** SD/HD start quickly. Heavier streams build half the configured reserve first. */
internal fun iptvLoadControl(bufferSeconds: Int, memoryBudgetBytes: Int): IptvStartup {
    val reserveMs = bufferSeconds.coerceIn(2, 60) * 1000
    // Refill immediately below the high-water mark, even after a full pause.
    // Keep the extra segment allowance and the independent heap limit.
    val refillMs = reserveMs.coerceAtLeast(5_000) + 5_000
    return IptvStartup(reserveMs, memoryBudgetBytes, refillMs)
}

// Called on the playback thread, using the selected stream rather than panel resolution.
internal class IptvStartup(
    private val reserveMs: Int,
    private val memoryBudgetBytes: Int,
    refillMs: Int,
    private val now: () -> Long = SystemClock::elapsedRealtime,
) : DefaultLoadControl(
    DefaultAllocator(true, C.DEFAULT_BUFFER_SEGMENT_SIZE),
    refillMs, refillMs, 1_000, reserveMs.coerceAtMost(5_000),
    memoryBudgetBytes, false, 0, false,
) {
    private var period: MediaPeriodId? = null
    @Volatile var startupMs = 1_000
        private set
    private var started = false
    private var firstReadyMs = -1L
    private var progressMs = 0L
    private var peakUs = 0L

    override fun onTracksSelected(
        playerId: PlayerId, timeline: Timeline, mediaPeriodId: MediaPeriodId,
        renderers: Array<out Renderer>, trackGroups: TrackGroupArray,
        trackSelections: Array<out ExoTrackSelection>,
    ) {
        super.onTracksSelected(playerId, timeline, mediaPeriodId, renderers, trackGroups, trackSelections)
        if (period != mediaPeriodId) {
            period = mediaPeriodId
            started = false
            firstReadyMs = -1L
            peakUs = 0L
        }
        val selections: Array<out ExoTrackSelection?> = trackSelections
        val heavy = selections.any { selection ->
            val format = selection?.selectedFormat ?: return@any false
            when (qualityClass(format.width, format.height)) {
                "Full HD", "4K" -> true
                else -> false
            }
        }
        startupMs = if (heavy) reserveMs / 2 else 1_000
    }

    override fun shouldStartPlayback(parameters: LoadControl.Parameters): Boolean {
        if (!super.shouldStartPlayback(parameters)) return false
        if (startupMs > 1000 && !started && !parameters.rebuffering && parameters.playWhenReady &&
            parameters.bufferedDurationUs < startupMs * 1000L &&
            allocator.totalBytesAllocated < memoryBudgetBytes) {
            val time = now()
            if (firstReadyMs < 0) firstReadyMs = time
            if (parameters.bufferedDurationUs > peakUs || peakUs == 0L) {
                peakUs = parameters.bufferedDurationUs
                progressMs = time
            }
            // A short playlist or stalled download must not lock the channel at startup.
            if (time - progressMs < 10_000 && time - firstReadyMs < 60_000) return false
        }
        started = true
        return true
    }
}

/** Leave half of the heap (and at least 32 MiB of current headroom) for UI/EPG. */
internal fun iptvMemoryBudget(heapLimitBytes: Long, heapUsedBytes: Long): Int {
    val mib = 1024L * 1024
    return minOf(96 * mib, heapLimitBytes / 2, heapLimitBytes - heapUsedBytes - 32 * mib)
        .coerceAtLeast(4 * mib).toInt()
}
