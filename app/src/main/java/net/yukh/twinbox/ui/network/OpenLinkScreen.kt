package net.yukh.twinbox.ui.network

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.net.mediaUri
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.readClipboardText
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Live

// Scoped to the navigation entry so signed URLs never enter saved instance state.
internal class LinkDraft : androidx.lifecycle.ViewModel() {
    val text = mutableStateOf("")
    var fromButton = false
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OpenLinkScreen(draft: LinkDraft, onPlay: (NetworkMedia) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    val playFocus = remember { FocusRequester() }
    var value by draft.text
    val returnToPlay = remember { draft.fromButton }
    if (isTvDevice() && returnToPlay) net.yukh.twinbox.ui.common.AutoFocus(playFocus)
    var error by remember { mutableStateOf("") }

    fun play() {
        val uri = mediaUri(value)
        if (uri == null) {
            error = appText(R.string.invalid_stream_url)
            return
        }
        onPlay(NetworkMedia(uri.toString(), uri.host))
    }

    ScreenScaffold(appText(R.string.open_network_link)) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = screenContentPad(), vertical = 8.dp),
        ) {
            TvTextField(
                value,
                { value = it; error = "" },
                appText(R.string.stream_url),
                autoFocus = isTvDevice() && !returnToPlay,
                actionFocus = playFocus,
                onDone = { draft.fromButton = false; play() },
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(appText(R.string.play), { draft.fromButton = true; play() }, focusRequester = playFocus)
                PillButton(appText(R.string.paste_from_clipboard), {
                    val clipboard = readClipboardText(context)
                    if (clipboard.isBlank()) error = appText(R.string.clipboard_is_empty)
                    else {
                        value = clipboard
                        error = ""
                    }
                })
                PillButton(appText(R.string.cancel), onBack)
            }
            if (error.isNotBlank()) Text(error, color = Live, modifier = Modifier.padding(top = 12.dp))
        }
    }
}
