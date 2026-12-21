package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.VideoViewMode
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.screenContentPad

internal fun videoViewModeLabel(mode: VideoViewMode): String = appText(
    when (mode) {
        VideoViewMode.FIT -> R.string.video_view_fit
        VideoViewMode.STRETCH -> R.string.video_view_stretch
        VideoViewMode.ORIGINAL -> R.string.video_view_original
    },
)

private fun videoViewModeDescription(mode: VideoViewMode): String = appText(
    when (mode) {
        VideoViewMode.FIT -> R.string.video_view_fit_description
        VideoViewMode.STRETCH -> R.string.video_view_stretch_description
        VideoViewMode.ORIGINAL -> R.string.video_view_original_description
    },
)

@Composable
internal fun VideoViewModeScreen(current: VideoViewMode, actions: (@Composable () -> Unit)? = null, onSelect: (VideoViewMode) -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    AutoFocus(selectedFocus)
    ScreenScaffold(appText(R.string.video_view_mode), subtitle = appText(R.string.shared_iptv_smb_setting), actions = actions ?: {}, showBack = actions == null) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = screenContentPad()),
        ) {
            for (mode in VideoViewMode.entries) {
                SettingsRow(
                    title = videoViewModeLabel(mode),
                    subtitle = videoViewModeDescription(mode),
                    trailing = if (mode == current) appText(R.string.selected_option) else "",
                    focusRequester = if (mode == current) selectedFocus else null,
                ) { onSelect(mode) }
            }
        }
    }
}
