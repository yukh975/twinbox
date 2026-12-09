package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.TextMain

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EpgScreen(initial: String, onSave: (String) -> Unit, onBack: () -> Unit) {
    val pad = screenContentPad()
    val primaryFocus = remember { FocusRequester() }
    var epg by remember { mutableStateOf(initial) }
    Column(Modifier.fillMaxSize().background(Bg)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(appText(R.string.program_guide), fontSize = 30.sp, color = TextMain)
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = pad).weight(1f)) {
            TvTextField(
                value = epg,
                onValueChange = { epg = it },
                label = appText(R.string.program_guide_url),
                placeholder = "https://…/epg.xml.gz",
                autoFocus = true,
                actionFocus = primaryFocus,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(16.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(appText(R.string.save), { onSave(epg.trim()); onBack() }, focusRequester = primaryFocus)
                PillButton(appText(R.string.cancel), onBack)
            }
        }
        HintBar(listOf("OK" to appText(R.string.keyboard), "BACK" to appText(R.string.back)))
    }
}
