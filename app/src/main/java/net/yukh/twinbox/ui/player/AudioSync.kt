package net.yukh.twinbox.ui.player

import android.content.Context
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.ForwardingAudioSink
import net.yukh.twinbox.data.SeriesAudio

// The video renderer follows the audio clock. Advance it to hear the sound later.
// Keep the sink's unknown-position sentinel, including immediately after a seek.
internal class SyncRenderers(context: Context, private val offsetUs: Long, private val textDelayUs: Long) : DefaultRenderersFactory(context) {
    override fun buildTextRenderers(context: Context, output: androidx.media3.exoplayer.text.TextOutput,
        outputLooper: android.os.Looper, extensionRendererMode: Int, out: ArrayList<androidx.media3.exoplayer.Renderer>) {
        val start = out.size
        super.buildTextRenderers(context, output, outputLooper, extensionRendererMode, out)
        if (textDelayUs == 0L) return
        for (i in start until out.size) {
            val base = out[i]
            out[i] = object : androidx.media3.exoplayer.Renderer by base {
                override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
                    base.render(positionUs - textDelayUs, elapsedRealtimeUs)
                }
            }
        }
    }

    override fun buildAudioSink(context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink? {
        val sink = super.buildAudioSink(context, enableFloatOutput, enableAudioTrackPlaybackParams) ?: return null
        return object : ForwardingAudioSink(sink) {
            override fun getCurrentPositionUs(sourceEnded: Boolean): Long {
                val us = super.getCurrentPositionUs(sourceEnded)
                return if (us == AudioSink.CURRENT_POSITION_NOT_SET) us else (us + offsetUs).coerceAtLeast(0)
            }
        }
    }
}

// Track group IDs and VLC stream IDs are specific to a file.
internal fun SeriesAudio.matchAudio(tracks: List<TrackChoice>): Int {
    val matching = tracks.indices.filter { language.isEmpty() || tracks[it].language.equals(language, true) }
    if (label.isNotEmpty()) {
        val named = matching.filter { tracks[it].trackName.equals(label, true) }
        if (named.isNotEmpty()) return if (ordinal in named) ordinal else named.first()
    }
    if (ordinal in matching && (language.isNotEmpty() || tracks[ordinal].language.isEmpty())) return ordinal
    return if (language.isNotEmpty()) matching.firstOrNull() ?: -1 else -1
}
