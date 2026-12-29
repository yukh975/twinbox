package net.yukh.twinbox.ui.iptv

import android.view.Gravity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.theme.*

@Composable
internal fun ReminderObserver(repo: AppRepo, watch: (TvChannel) -> Unit) {
    val owner = LocalLifecycleOwner.current
    val context = LocalContext.current.applicationContext
    LaunchedEffect(owner) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) { Reminders.observe(context) }
    }
    val requested = Reminders.requested
    val current = requested?.takeIf { it in Reminders.due } ?: Reminders.due.firstOrNull() ?: return
    key(current) {
        var opening by remember { mutableStateOf(requested == current) }
        var missing by remember { mutableStateOf(false) }
        val play by rememberUpdatedState(watch)
        fun close() = Reminders.change(context, current, false)
        LaunchedEffect(opening, requested) {
            if (!opening && requested != current) return@LaunchedEffect
            // A cold launch from the notification can precede restoration of cached playlists.
            owner.lifecycle.withResumed { }
            withTimeoutOrNull(12_000) {
                repo.channels.map { current.resolve(it) }.first { it != null }
            }
            owner.lifecycle.withResumed {
                if (!current.active(System.currentTimeMillis()) || !Reminders.contains(context, current)) {
                    Reminders.refresh(context)
                    return@withResumed
                }
                val selected = current.resolve(repo.channels.value)
                if (selected == null) {
                    missing = true
                    opening = false
                    Reminders.clearRequest(current)
                } else {
                    close()
                    play(selected)
                }
            }
        }
        ReminderPrompt(current, opening || requested == current, missing, ::close) { opening = true }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ReminderPrompt(item: Reminder, opening: Boolean, missing: Boolean,
                           close: () -> Unit, watch: () -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(dismissOnClickOutside = false)) {
        AmbientDialogKeys()
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            window?.setGravity(Gravity.BOTTOM)
            window?.setDimAmount(0f)
        }
        val focus = remember { FocusRequester() }
        AutoFocus(focus, opening)
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(bottom = 24.dp)
            .background(PanelHi, RoundedCornerShape(16.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(appText(R.string.epg_now) + " · " + item.channel + " · " + item.start.hhmm() + "–" + item.end.hhmm(),
                color = Accent, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(item.title, color = TextMain, fontSize = 19.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (opening || missing) Text(appText(if (opening) R.string.epg_opening else R.string.epg_missing),
                color = TextDim)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!opening) PillButton(appText(if (missing) R.string.retry else R.string.watch_150),
                    watch, focusRequester = focus)
                PillButton(appText(R.string.close), close, focusRequester = focus.takeIf { opening })
            }
        }
    }
}
