package net.yukh.twinbox.ui.player

import android.view.ViewGroup
import android.graphics.Color
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import net.yukh.twinbox.data.SubtitleColor
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import net.yukh.twinbox.data.VideoViewMode
import net.yukh.twinbox.ui.common.tvSafeAreaPadding

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
internal fun VideoSurface(exo: ExoPlayer, playing: Boolean, videoSize: VideoSize, mode: VideoViewMode,
    subtitlePercent: Int, subtitleColor: SubtitleColor, capture: ResumePreview, iptv: Boolean) {
    val stretch = mode == VideoViewMode.STRETCH
    val frame = if (stretch) Modifier else Modifier.tvSafeAreaPadding()
    BoxWithConstraints(
        Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).then(frame),
        contentAlignment = Alignment.Center,
    ) {
        val width = videoSize.width * videoSize.pixelWidthHeightRatio
        val height = videoSize.height.toFloat()
        val surfaceSize = if (stretch || width <= 0f || height <= 0f) {
            Modifier.fillMaxSize()
        } else {
            val fit = minOf(constraints.maxWidth / width, constraints.maxHeight / height)
            val scale = if (mode == VideoViewMode.ORIGINAL) fit.coerceAtMost(1f) else fit
            with(LocalDensity.current) {
                Modifier.size((width * scale).toDp(), (height * scale).toDp())
            }
        }
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    isFocusable = false
                    descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
                    useController = false
                    subtitleView?.apply {
                        if (subtitlePercent != 100) {
                            setApplyEmbeddedFontSizes(false)
                            setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * subtitlePercent / 100f)
                        }
                        if (subtitleColor != SubtitleColor.AUTO) {
                            val color = when (subtitleColor) {
                                SubtitleColor.YELLOW -> Color.YELLOW
                                SubtitleColor.CYAN -> Color.CYAN
                                else -> Color.WHITE
                            }
                            setApplyEmbeddedStyles(false)
                            setStyle(CaptionStyleCompat(color, Color.TRANSPARENT, Color.TRANSPARENT,
                                CaptionStyleCompat.EDGE_TYPE_OUTLINE, Color.BLACK, null))
                        }
                    }
                }
            },
            update = {
                it.resizeMode = if (stretch) AspectRatioFrameLayout.RESIZE_MODE_FILL else AspectRatioFrameLayout.RESIZE_MODE_FIT
                // IPTV has its own progress indicator including the low-buffer warning.
                it.setShowBuffering(if (iptv) PlayerView.SHOW_BUFFERING_NEVER else PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                it.player = exo
                capture.surface = it.videoSurfaceView as? android.view.SurfaceView
                // Keep this on the view so releasing an old channel cannot turn off the new one's flag.
                it.keepScreenOn = playing
            },
            modifier = surfaceSize,
        )
    }
}
