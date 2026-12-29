package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import net.yukh.twinbox.ui.common.AutoFocus

@Composable
internal fun <T> OptionRow(title: String, value: T, options: List<T>, label: (T) -> String,
    select: (T) -> Unit, detail: String? = null) {
    var show by remember { mutableStateOf(false) }
    if (detail == null) SettingsRow(title, trailing = label(value)) { show = true }
    else SettingsRow(title, subtitle = listOf(label(value), detail).filter { it.isNotEmpty() }.joinToString(" · ")) {
        show = true
    }
    if (show) Dialog(onDismissRequest = { show = false }) {
        val focus = remember { FocusRequester() }
        val initial = options.indexOf(value).coerceAtLeast(0)
        AutoFocus(focus)
        Surface(shape = MaterialTheme.shapes.large) {
            Column(Modifier.padding(16.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                LazyColumn(state = rememberLazyListState(initial),
                    modifier = Modifier.weight(1f, fill = false)) {
                    itemsIndexed(options) { index, option ->
                        SettingsRow(label(option), checked = value == option, focusRequester = focus.takeIf { index == initial }) {
                            show = false
                            select(option)
                        }
                    }
                }
                TextButton(onClick = { show = false }) { Text(androidx.compose.ui.res.stringResource(android.R.string.cancel)) }
            }
        }
    }
}
