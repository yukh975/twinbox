package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.ui.common.AmbientDialogKeys
import net.yukh.twinbox.ui.common.wakeFocus
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalWindowInfo
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.theme.*

@Composable
internal fun GroupReset(repo: AppRepo, group: SettingsGroup, title: String) {
    val state by repo.state.collectAsStateWithLifecycle()
    ResetControl(title, state != state.defaultsFor(group)) { repo.resetGroup(group) }
}

@Composable
internal fun ResetControl(title: String, enabled: Boolean, apply: () -> Boolean) {
    var confirm by remember { mutableStateOf(false) }
    var restore by rememberSaveable { mutableStateOf(false) }
    var message by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val label = appText(R.string.section_reset)
    fun dismiss() { confirm = false; restore = true }
    val window = LocalWindowInfo.current
    LaunchedEffect(restore, enabled) {
        if (restore) {
            snapshotFlow { window.isWindowFocused }.first { it }
            withFrameNanos { }
            focus.requestWhenReady()
            restore = false
        }
    }
    LaunchedEffect(message) {
        if (message != 0) { delay(3000); message = 0 }
    }
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
        // Keep a D-pad target even when restoring defaults disables its action.
        var focused by remember { mutableStateOf(false) }
        val shape = RoundedCornerShape(16.dp)
        Text(label, Modifier.wakeFocus().focusRequester(focus).focusProperties { canFocus = true }.onFocusChanged { focused = it.isFocused }
            .background(if (focused) FocusBg else Panel, shape)
            .border(1.dp, if (focused) Accent else TextDim, shape)
            .then(if (enabled) Modifier.clickable { message = 0; confirm = true }
                  else Modifier.focusable().semantics { disabled() })
            .padding(horizontal = 16.dp, vertical = 10.dp), color = if (enabled) TextMain else TextDim)
        if (message != 0) Text(appText(message), Modifier.padding(6.dp),
            color = if (message == R.string.section_done) Accent else Live)
    }
    if (confirm) Dialog(onDismissRequest = ::dismiss) {
        AmbientDialogKeys()
        val cancel = remember { FocusRequester() }
        val dialogWindow = LocalWindowInfo.current
        LaunchedEffect(cancel) {
            snapshotFlow { dialogWindow.isWindowFocused }.first { it }
            cancel.requestWhenReady()
        }
        Column(Modifier.background(Bg, RoundedCornerShape(18.dp)).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(appText(R.string.section_confirm, title), color = TextMain)
            PillButton(appText(R.string.section_apply), {
                dismiss()
                message = if (apply()) R.string.section_done else R.string.could_not_save_settings
            }, enabled = enabled)
            PillButton(appText(R.string.cancel), ::dismiss, Modifier.focusProperties { canFocus = true }, focusRequester = cancel)
        }
    }
}
