package net.yukh.twinbox.ui.smb

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.SettingsRow

internal data class SearchPage(val hits: List<SmbItem> = emptyList(), val skipped: Int = 0,
    val limited: Boolean = false, val complete: Boolean = false)

internal suspend fun searchFolder(root: String, query: String, list: suspend (String) -> List<SmbItem>,
    progress: (SearchPage) -> Unit): SearchPage {
    val needle = query.trim()
    if (needle.isEmpty()) return SearchPage(complete = true)
    val hits = mutableListOf<SmbItem>()
    val folders = ArrayDeque<String>()
    folders.add(root)
    val seen = hashSetOf(root)
    var errors = 0
    var limited = false
    var lastCount = 0
    while (folders.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val dir = folders.removeFirst()
        val entries = try { list(dir) }
            catch (cancel: CancellationException) { throw cancel }
            catch (_: Exception) { errors++; continue }
        for (f in entries) {
            currentCoroutineContext().ensureActive()
            if (f.name.isBlank() || f.name == "." || f.name == ".." || '/' in f.name || '\\' in f.name ||
                f.path != (if (dir.isEmpty()) f.name else "$dir/${f.name}")) continue
            if (!f.isSubtitle && f.name.contains(needle, ignoreCase = true)) {
                hits.add(f)
                if (hits.size == 200) return SearchPage(hits, errors, true, true)
            }
            if (f.isDir) {
                if (seen.size >= 3000 || f.path.length >= 4096) limited = true
                else if (seen.add(f.path)) folders.add(f.path)
            }
        }
        if (hits.size > lastCount) {
            progress(SearchPage(hits.toList(), errors))
            lastCount = hits.size
        }
    }
    return SearchPage(hits, errors, limited, true)
}

@Composable
internal fun SearchDialog(folder: String, list: suspend (String) -> List<SmbItem>,
    close: () -> Unit, choose: (SmbItem) -> Unit) {
    var query by remember { mutableStateOf("") }
    var request by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf(SearchPage()) }
    var busy by remember { mutableStateOf(false) }
    fun start() {
        if (query.isNotBlank()) { result = SearchPage(); busy = true; request++ }
    }
    LaunchedEffect(request, busy) {
        if (!busy) return@LaunchedEffect
        val text = query
        val token = request
        result = withContext(Dispatchers.IO) {
            searchFolder(folder, text, list) { page ->
                if (busy && token == request && text == query) result = page
            }
        }
        busy = false
    }
    Dialog(onDismissRequest = close) {
        AmbientDialogKeys()
        val button = remember { FocusRequester() }
        Surface(shape = MaterialTheme.shapes.medium) {
            LazyColumn(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    TvTextField(query, {
                        if (it != query) { busy = false; result = SearchPage(); query = it }
                    }, appText(R.string.find_nested), keyboardType = KeyboardType.Text,
                        autoFocus = true, actionFocus = button, onDone = ::start)
                }
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(appText(if (busy) R.string.stop else R.string.find_go),
                            { if (busy) busy = false else start() }, focusRequester = button)
                        PillButton(appText(R.string.close), close)
                    }
                }
                if (busy) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                if (result.limited) item { Text(appText(R.string.find_limit)) }
                if (result.skipped > 0) item { Text(appText(R.string.find_skipped, result.skipped)) }
                if (result.complete && result.hits.isEmpty()) item { Text(appText(R.string.find_none)) }
                items(result.hits) { hit ->
                    SettingsRow(hit.name, subtitle = hit.path.substringBeforeLast('/', "")) { choose(hit) }
                }
            }
        }
    }
}
