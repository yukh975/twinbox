package net.yukh.twinbox.ui.photos

import android.view.ViewGroup
import androidx.compose.foundation.layout.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import net.yukh.twinbox.data.*
import net.yukh.twinbox.net.SmbProxy

/** A clip owns its decoder and proxy entry only while it is visible. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun SlideVideo(repo: AppRepo, proxy: SmbProxy, file: PhotoFile, play: Boolean, sound: Boolean,
    source: ((PhotoFile) -> String)?, firstFrame: () -> Unit, advance: (Boolean) -> Unit) {
    val context = LocalContext.current
    val player = remember { ExoPlayer.Builder(context).build() }
    var buffering by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<Boolean?>(null) }
    val displayed by rememberUpdatedState(firstFrame)
    DisposableEffect(player) {
        val item = file.item
        val url = source?.invoke(file) ?: proxy.urlFor(item.name, {
            if (item.size > 0) item.size else repo.media.length(file.share, item.path)
        }) { repo.media.stream(file.share, item.path, it) }
        player.addListener(object : Player.Listener {
            private var rendered = false
            override fun onRenderedFirstFrame() {
                if (!rendered) { rendered = true; displayed() }
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                buffering = playbackState == Player.STATE_BUFFERING
                if (playbackState == Player.STATE_ENDED) result = true
            }
            override fun onPlayerError(error: PlaybackException) { result = false }
        })
        player.volume = if (sound) 1f else 0f
        player.setAudioAttributes(AudioAttributes.DEFAULT, sound)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        player.setMediaItem(MediaItem.fromUri(url))
        player.prepare()
        onDispose {
            player.release()
            proxy.remove(url.substringAfterLast('/'))
        }
    }
    LaunchedEffect(play, sound) {
        player.volume = if (sound) 1f else 0f
        player.setAudioAttributes(AudioAttributes.DEFAULT, sound)
        player.playWhenReady = play
    }
    LaunchedEffect(result, play) { if (play) result?.let(advance) }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AndroidView(factory = { ctx -> PlayerView(ctx).apply {
            useController = false
            isFocusable = false
            isClickable = false
            descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            this.player = player
        } }, modifier = Modifier.fillMaxSize(), onRelease = { it.player = null })
        if (buffering) CircularProgressIndicator()
    }
}
