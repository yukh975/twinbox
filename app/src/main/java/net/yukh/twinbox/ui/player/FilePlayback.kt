package net.yukh.twinbox.ui.player

import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer

/** Both engines share the controls, skip accumulator, resume state and end-of-file handling. */
internal interface FilePlayback {
    val currentPosition: Long
    val duration: Long
    val playWhenReady: Boolean
    val ended: Boolean
    val canSeek: Boolean
    val hasVideo: Boolean
    fun play()
    fun pause()
    fun stop()
    fun seekTo(ms: Long, fast: Boolean = false)
    fun release()
}

internal class Media3Playback(private val player: ExoPlayer) : FilePlayback {
    override val currentPosition get() = player.currentPosition
    override val duration get() = player.duration
    override val playWhenReady get() = player.playWhenReady
    override val ended get() = player.playbackState == Player.STATE_ENDED
    override val canSeek get() = player.isCurrentMediaItemSeekable
    override val hasVideo get() = player.videoFormat != null
    override fun play() = player.play()
    override fun pause() = player.pause()
    override fun stop() = player.stop()
    override fun seekTo(ms: Long, fast: Boolean) = player.seekTo(ms)
    override fun release() = player.release()
}
