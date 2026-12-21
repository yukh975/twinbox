package net.yukh.twinbox.ui.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource

/** Use the requested portion of the live window with a safer fallback for expired segments. */
internal class IptvLiveMediaSource(
    source: MediaSource,
    private val bufferSeconds: Int,
    private val conservativeStart: Boolean = false,
) : WrappingMediaSource(source) {
    override fun onChildSourceInfoRefreshed(newTimeline: Timeline) {
        refreshSourceInfo(object : ForwardingTimeline(newTimeline) {
            override fun getWindow(index: Int, window: Timeline.Window, projectionUs: Long): Timeline.Window {
                super.getWindow(index, window, projectionUs)
                val live = window.liveConfiguration ?: return window
                val manifest = window.manifest as? HlsManifest ?: return window
                val segmentUs = manifest.mediaPlaylist.targetDurationUs
                if (!window.isLive || !window.isDynamic || window.durationUs == C.TIME_UNSET ||
                    window.defaultPositionUs == C.TIME_UNSET || segmentUs <= 0) return window
                val originalAheadUs = window.durationUs - window.defaultPositionUs
                // Large presets may need the entire advertised playlist. PlayerScreen retries
                // further from the boundary if the oldest segment has already expired.
                val marginUs = if (bufferSeconds > 30 && !conservativeStart) 0L else
                    manifest.mediaPlaylist.segments.getOrNull(2)?.relativeStartTimeUs
                        ?.takeIf { it > 0 } ?: (2 * segmentUs)
                val safeAheadUs = (window.durationUs - marginUs).coerceAtLeast(originalAheadUs)
                val desiredAheadUs = (bufferSeconds.coerceIn(2, 60) * 1_000_000L)
                    .coerceIn(originalAheadUs, safeAheadUs)
                var extraUs = desiredAheadUs - originalAheadUs
                if (live.targetOffsetMs == C.TIME_UNSET) return window
                if (live.maxOffsetMs != C.TIME_UNSET) {
                    extraUs = extraUs.coerceAtMost(((live.maxOffsetMs - live.targetOffsetMs) * 1000).coerceAtLeast(0))
                }
                val config = live.buildUpon()
                if (extraUs > 0) {
                    window.defaultPositionUs -= extraUs
                    config.setTargetOffsetMs(live.targetOffsetMs + extraUs / 1000)
                }
                // Preserve reserve gained during a pause even on a long playlist.
                if (live.minPlaybackSpeed <= 1f &&
                    (live.maxPlaybackSpeed == C.RATE_UNSET || live.maxPlaybackSpeed > 1f)) {
                    config.setMaxPlaybackSpeed(1f)
                }
                window.liveConfiguration = config.build()
                return window
            }
        })
    }
}

/** Keep the next HLS request inside the rolling playlist during a long pause. */
internal class PausedLiveWindow(private val player: androidx.media3.exoplayer.ExoPlayer) :
    androidx.media3.common.Player.Listener {
    private val window = Timeline.Window()

    override fun onTimelineChanged(timeline: Timeline, reason: Int) {
        if (player.playWhenReady || player.isLoading || timeline.isEmpty ||
            player.playbackState != androidx.media3.common.Player.STATE_READY) return
        timeline.getWindow(player.currentMediaItemIndex, window)
        if (!window.isDynamic || !window.isLive || !window.isSeekable) return
        val list = (window.manifest as? HlsManifest)?.mediaPlaylist ?: return
        val segmentMs = (list.segments.firstOrNull()?.durationUs ?: return) / 1000
        val buffered = player.totalBufferedDuration
        if (segmentMs <= 0) return
        // Window-relative positions can be negative while playing locally held samples.
        // Leave two segments for a playlist refresh and the next media download.
        val position = player.currentPosition
        val tail = position + buffered
        if (tail < 0) {
            // HLS can defer BehindLiveWindowException until every queued sample
            // is read. That never happens when paused. Recreate the period now.
            player.stop()
            player.seekToDefaultPosition()
            player.prepare()
            return
        }
        if (tail > 2 * segmentMs || buffered < segmentMs * 2) return
        // Seek only within retained samples. This frees room for one new segment.
        player.seekTo(position + segmentMs)
    }
}
