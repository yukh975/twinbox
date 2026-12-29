package net.yukh.twinbox.ui.settings

import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.theme.Live

@Composable
internal fun PinControl(repo: AppRepo, header: Boolean = false) {
    val mode by repo.parental.mode.collectAsStateWithLifecycle()
    var ask by remember { mutableStateOf<PinAction?>(null) }
    if (header) {
        if (mode == PinMode.OFF) return
        val locked = mode == PinMode.LOCKED
        PillButton(appText(if (locked) R.string.pin_open else R.string.pin_lock), {
            if (locked) ask = PinAction.UNLOCK else repo.parental.lock()
        })
    } else SettingsRow(appText(R.string.pin_parent), subtitle = appText(R.string.pin_help),
        checked = mode != PinMode.OFF) {
        ask = if (mode == PinMode.OFF) PinAction.SET else PinAction.REMOVE
    }
    ask?.let { action ->
        val scope = rememberCoroutineScope()
        var input by remember { mutableStateOf("") }
        var first by remember { mutableStateOf("") }
        var busy by remember { mutableStateOf(false) }
        var error by remember { mutableIntStateOf(0) }
        val title = when (action) {
            PinAction.SET -> if (first == "") R.string.pin_choose else R.string.pin_confirm
            PinAction.UNLOCK -> R.string.pin_open
            PinAction.REMOVE -> R.string.pin_disable
        }
        fun submit() {
            if (input.length != 4 || busy) return
            if (action == PinAction.SET && first.isEmpty()) {
                error = 0
                first = input
                input = ""
                return
            }
            if (action == PinAction.SET && first != input) {
                first = ""
                input = ""
                error = R.string.pin_mismatch
                return
            }
            busy = true
            val code = input
            scope.launch {
                val result = repo.parental.submit(action, code)
                busy = false
                input = ""
                when (result) {
                    PinResult.OK -> ask = null
                    PinResult.WAIT -> error = R.string.pin_wait
                    PinResult.WRONG -> error = R.string.pin_wrong
                    PinResult.ERROR -> error = R.string.pin_failed
                }
            }
        }
        key(title, error) {
            PhotoDialog(appText(title), { ask = null }) { focus ->
                val next = remember { androidx.compose.ui.focus.FocusRequester() }
                TvTextField(input, { if (!busy && it.length <= 4 && it.all { d -> d in '0'..'9' }) input = it },
                    appText(R.string.pin_digits), password = true, keyboardType = KeyboardType.NumberPassword,
                    focusRequester = focus, actionFocus = next, onDone = ::submit)
                if (busy) Text(appText(if (action == PinAction.SET) R.string.pin_saving else R.string.pin_checking))
                else if (error != 0) Text(appText(error), color = Live)
                PillButton(appText(if (action == PinAction.SET && first.isNotEmpty()) R.string.save else R.string.pin_ok),
                    ::submit, focusRequester = next, enabled = !busy && input.length == 4)
            }
        }
    }
}
