package net.yukh.twinbox.ui.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.hls.HlsManifest
import androidx.media3.exoplayer.source.ForwardingTimeline
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.WrappingMediaSource

/** Build the requested reserve inside the available live window, keeping old segments clear. */
internal class IptvLiveMediaSource(source: MediaSource, private val bufferSeconds: Int) : WrappingMediaSource(source) {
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
                // Keep two complete segments between the start and the expiring window edge.
                val safeAheadUs = (window.durationUs - 2 * segmentUs).coerceAtLeast(originalAheadUs)
                val desiredAheadUs = (bufferSeconds.coerceIn(2, 60) * 1_000_000L)
                    .coerceIn(originalAheadUs, safeAheadUs)
                var extraUs = desiredAheadUs - originalAheadUs
                if (live.targetOffsetMs == C.TIME_UNSET) return window
                if (live.maxOffsetMs != C.TIME_UNSET) {
                    extraUs = extraUs.coerceAtMost(((live.maxOffsetMs - live.targetOffsetMs) * 1000).coerceAtLeast(0))
                }
                if (extraUs <= 0) return window
                window.defaultPositionUs -= extraUs
                window.liveConfiguration = live.buildUpon()
                    .setTargetOffsetMs(live.targetOffsetMs + extraUs / 1000).build()
                return window
            }
        })
    }
}
