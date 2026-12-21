package net.yukh.twinbox.ui.iptv

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.ImportLinkBlock
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

@Composable
fun AddPlaylistScreen(
    onDone: () -> Unit,
    onCancel: () -> Unit,
    onImport: (url: String) -> Unit,
) {
    val nameFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    val pad = screenContentPad()
    val tv = isTvDevice()

    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderBackButton()
            Text(appText(R.string.playlist), fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
        }

        // На ТВ без прокрутки: клавиатура закрывает низ, а verticalScroll уводил
        // поле за курсором вверх, и строка пропадала с экрана в начале набора.
        // Ссылка — сразу под заголовком, над клавиатурой.
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = pad)
                .then(if (tv) Modifier else Modifier.imePadding().verticalScroll(rememberScrollState())),
        ) {
            TvTextField(
                value = url,
                onValueChange = { url = it },
                label = appText(R.string.playlist_url),
                placeholder = "http://…/playlist.m3u",
                autoFocus = tv,
                actionFocus = nameFocus,
                modifier = Modifier.fillMaxWidth(),
            )
            TvTextField(
                name, { name = it }, appText(R.string.name_optional),
                placeholder = appText(R.string.e_g_home_tv),
                focusRequester = nameFocus,
                actionFocus = primaryFocus,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                PillButton(appText(R.string.add), {
                    if (url.isNotBlank()) {
                        onImport(url.trim())
                        onDone()
                    }
                }, focusRequester = primaryFocus)
                PillButton(appText(R.string.cancel), onCancel)
            }
            Spacer(Modifier.height(16.dp))
            Text(appText(R.string.or_paste_the_link), fontSize = 14.sp, color = TextDim, modifier = Modifier.padding(bottom = 10.dp))
            ImportLinkBlock(
                upFocus = primaryFocus,
                onImported = { link -> onImport(link); onDone() },
                onRawPaste = { pasted -> url = pasted },
            )
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.keyboard), "↑ ↓" to appText(R.string.fields), "BACK" to appText(R.string.back)))
    }
}
