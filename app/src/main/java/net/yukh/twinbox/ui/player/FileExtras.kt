package net.yukh.twinbox.ui.player

import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.input.key.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.extractor.text.DefaultSubtitleParserFactory
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.SettingsRow
import java.io.ByteArrayOutputStream

@Composable
internal fun NextEpisode(name: String, foreground: Boolean, cancel: () -> Unit, next: () -> Unit) {
    var left by remember(name) { mutableIntStateOf(5) }
    val proceed by rememberUpdatedState(next)
    LaunchedEffect(foreground, name) {
        if (!foreground) return@LaunchedEffect
        while (left > 0) { delay(1000); left-- }
        proceed()
    }
    val focus = remember { FocusRequester() }
    AlertDialog(onDismissRequest = cancel, title = { Text(appText(R.string.up_next_file, left)) },
        text = { Text(name) }, confirmButton = {
            AutoFocus(focus)
            PillButton(appText(R.string.play), next, focusRequester = focus)
        }, dismissButton = { PillButton(appText(R.string.cancel), cancel) })
}

private fun subtitleMime(path: String) = when (path.substringAfterLast('.').lowercase()) {
    "srt" -> MimeTypes.APPLICATION_SUBRIP
    "ass" -> MimeTypes.TEXT_SSA
    "vtt" -> MimeTypes.TEXT_VTT
    else -> null
}

internal fun subtitleFiles(video: String, items: List<SmbItem>): List<String> {
    val stem = video.substringAfterLast('/').substringBeforeLast('.')
    return items.filter { !it.isDir && subtitleMime(it.name) != null }
        .sortedByDescending { it.name.startsWith("$stem.", ignoreCase = true) }
        .map { it.path }
}

@Composable
internal fun SubtitleFileDialog(files: List<String>, current: String?, close: () -> Unit, select: (String) -> Unit) {
    Dialog(onDismissRequest = close) {
        val index = files.indexOf(current).coerceAtLeast(0)
        val focus = remember { FocusRequester() }
        AutoFocus(focus)
        Surface(shape = MaterialTheme.shapes.medium) {
            Column(Modifier.padding(12.dp)) {
                Text(appText(R.string.other_subs))
                LazyColumn(state = rememberLazyListState(index), modifier = Modifier.weight(1f, false)) {
                    itemsIndexed(files) { i, file ->
                        SettingsRow(file.substringAfterLast('/'), focusRequester = focus.takeIf { i == index }) { select(file) }
                    }
                }
                PillButton(appText(R.string.cancel), close)
            }
        }
    }
}

@Composable
internal fun ExternalCaptions(repo: AppRepo, share: Share, path: String, playback: FilePlayback,
    offsetUs: Long, size: Int, controls: Boolean, onFailure: () -> Unit) {
    val context = LocalContext.current
    val view = remember(context) { SubtitleView(context) }
    AndroidView(factory = { view }, modifier = Modifier.fillMaxSize().padding(bottom = if (controls) 92.dp else 16.dp),
        update = { it.setFractionalTextSize(SubtitleView.DEFAULT_TEXT_SIZE_FRACTION * size / 100f) })
    LaunchedEffect(path, playback, offsetUs) {
        view.setCues(emptyList())
        try {
            val sub = withContext(Dispatchers.IO) {
                val bytes = ByteArrayOutputStream()
                repo.media.stream(share, path, 0).use { input ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        ensureActive()
                        val count = input.read(buffer)
                        if (count < 0) break
                        require(bytes.size() + count <= 2 * 1024 * 1024)
                        bytes.write(buffer, 0, count)
                    }
                }
                val format = Format.Builder().setSampleMimeType(subtitleMime(path)).build()
                DefaultSubtitleParserFactory().create(format)
                    .parseToLegacySubtitle(bytes.toByteArray(), 0, bytes.size())
            }
            require(sub.eventTimeCount > 0)
            var last = Int.MIN_VALUE
            while (isActive) {
                val time = playback.currentPosition * 1000L - offsetUs
                val next = sub.getNextEventTimeIndex(time)
                if (next != last) { view.setCues(sub.getCues(time)); last = next }
                delay(if (playback.playWhenReady) 100L else 300L)
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            onFailure()
            Toast.makeText(context, appText(R.string.sub_failed), Toast.LENGTH_SHORT).show()
        }
    }
}

internal fun jumpTarget(parts: List<String>, durationMs: Long): Long? {
    if (parts.size != 3 || parts.all { it.isEmpty() }) return null
    val (h, m, s) = parts.map { if (it.isEmpty()) 0 else it.toIntOrNull() ?: return null }
    if (h !in 0..999 || m !in 0..59 || s !in 0..59) return null
    return ((h * 3600L + m * 60L + s) * 1000).takeIf { it < durationMs }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun JumpDialog(durationMs: Long, close: () -> Unit, seek: (Long) -> Unit) {
    var parts by remember { mutableStateOf(listOf("", "", "")) }
    val target = jumpTarget(parts, durationMs)
    val focus = remember { List(3) { FocusRequester() } }
    net.yukh.twinbox.ui.photos.PhotoDialog(appText(R.string.jump_limit, durationMs.clock()), close) { first ->
        val tv = isTvDevice()
        val keyboard = LocalSoftwareKeyboardController.current
        // Pre-IME handlers may outlive the recomposition that enabled the button.
        val canJump by rememberUpdatedState(target != null)
        fun toButton(event: KeyEvent): Boolean {
            if (!tv || !canJump || event.type != KeyEventType.KeyDown ||
                event.key != Key.DirectionDown) return false
            keyboard?.hide()
            focus.last().requestFocus()
            return true
        }
        // The TV keyboard gets first refusal on arrows unless intercepted before the IME.
        Row(Modifier.fillMaxWidth().onPreInterceptKeyBeforeSoftKeyboard(::toButton)
            .onPreviewKeyEvent(::toButton), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(R.string.jump_hr, R.string.jump_min, R.string.jump_sec).forEachIndexed { i, label ->
                val next = focus[i]
                TvTextField(parts[i], { v ->
                    if (v.length <= (if (i == 0) 3 else 2) && v.all(Char::isDigit))
                        parts = parts.toMutableList().also { it[i] = v }
                }, appText(label), Modifier.weight(1f), placeholder = "00",
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.Number,
                    focusRequester = if (i == 0) first else focus[i - 1],
                    actionFocus = next, downFocus = focus.last(), onDone = {
                        if (i == 2) target?.let(seek) else next.requestFocus()
                    })
            }
        }
        if (parts.any { it.isNotEmpty() } && target == null)
            Text(appText(R.string.jump_invalid), color = net.yukh.twinbox.ui.theme.Live)
        PillButton(appText(R.string.jump_go), { target?.let(seek) }, focusRequester = focus.last(), enabled = target != null)
    }
}
