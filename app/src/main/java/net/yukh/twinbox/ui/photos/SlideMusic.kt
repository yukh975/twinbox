package net.yukh.twinbox.ui.photos

import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import net.yukh.twinbox.data.*
import net.yukh.twinbox.net.SmbProxy

@Composable
internal fun SlideMusic(repo: AppRepo, state: AppState, proxy: SmbProxy, folder: PhotoRef, play: Boolean) {
    var started by remember(folder) { mutableStateOf(false) }
    LaunchedEffect(play, folder) { if (play) started = true }
    if (!started) return
    val share = state.shares.firstOrNull { it.id == folder.shareId } ?: return
    val files by produceState(emptyList<net.yukh.twinbox.smb.SmbItem>(), folder) {
        value = tryPhoto { repo.media.list(share, folder.path) }?.filter { it.isAudio }.orEmpty()
    }
    if (files.isEmpty()) return
    val context = LocalContext.current
    val player = remember(files) { ExoPlayer.Builder(context).build() }
    DisposableEffect(player) {
        val tracks = files.map { item -> MediaItem.fromUri(proxy.urlFor(item.name, { if (item.size > 0) item.size else repo.media.length(share, item.path) }) {
            repo.media.stream(share, item.path, it)
        }) }
        player.setAudioAttributes(AudioAttributes.DEFAULT, true)
        player.volume = state.photos.volume / 100f
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(object : Player.Listener {
            var errors = 0
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_READY) errors = 0
            }
            override fun onPlayerError(error: PlaybackException) {
                if (++errors < tracks.size) {
                    player.seekToNextMediaItem()
                    player.prepare()
                }
            }
        })
        player.setMediaItems(tracks)
        player.prepare()
        onDispose {
            player.release()
            tracks.forEach { track -> track.localConfiguration?.uri?.lastPathSegment?.let { proxy.remove(it) } }
        }
    }
    LaunchedEffect(player, play) { player.playWhenReady = play }
}
