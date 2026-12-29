package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.visibleChannels
import net.yukh.twinbox.iptv.visibilityKey
import net.yukh.twinbox.ui.common.*

@Composable
internal fun ChannelVisibility(repo: AppRepo, close: () -> Unit) {
    val all by repo.sourceChannels.collectAsStateWithLifecycle()
    val state by repo.state.collectAsStateWithLifecycle()
    val pin by repo.parental.mode.collectAsStateWithLifecycle()
    val hidden = state.hideAdultCategories || pin == net.yukh.twinbox.data.PinMode.LOCKED
    val channels = remember(all, hidden) { all.visibleChannels(hidden) }
    var groups by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    Dialog(onDismissRequest = close) {
        Surface {
            Column(Modifier.padding(14.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    PillButton(appText(if (groups) R.string.show_individual else R.string.show_categories), {
                        groups = !groups
                        query = ""
                    })
                    PillButton(appText(R.string.close), close)
                }
                TvTextField(query, { query = it }, appText(R.string.visible_channels), Modifier.fillMaxWidth())
                val rows = remember(channels, groups, query) {
                    if (groups) channels.map { it.group }.distinct().filter { it.contains(query, true) }.map { it to it }
                    else channels.filter { it.name.contains(query, true) }.map { it.visibilityKey to "${it.name} · ${it.group}" }
                }
                val hidden = if (groups) state.hiddenGroups else state.hiddenChannels
                key(groups, query) {
                    LazyColumn(Modifier.weight(1f, false)) {
                        items(rows) { (id, title) ->
                            SettingsRow(title, checked = id !in hidden) { repo.toggleVisibility(id, groups) }
                        }
                    }
                }
            }
        }
    }
}
