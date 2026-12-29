package net.yukh.twinbox.ui.settings

import android.content.Intent
import android.media.MediaCodecList
import android.os.Build
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.yukh.twinbox.BuildConfig
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.ErrorLog
import net.yukh.twinbox.ui.common.PillButton

@Composable
internal fun Diagnostics(log: ErrorLog, close: () -> Unit) {
    val context = LocalContext.current
    val entries by log.events.collectAsStateWithLifecycle()
    val codecs by produceState<String?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filterNot { it.isEncoder }
                    .flatMap { it.supportedTypes.toList() }.distinct().sorted().joinToString(", ")
            }.getOrDefault("—")
        }
    }
    val versions = "Twinbox ${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
    var failed by remember { mutableStateOf(false) }
    Dialog(onDismissRequest = close) {
        Surface {
            LazyColumn(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                item { PillButton(appText(R.string.close), close) }
                item { Text("${Build.MANUFACTURER} ${Build.MODEL}\n$versions") }
                item { Text(appText(R.string.diag_export_note)) }
                if (codecs != null) item {
                    PillButton(appText(R.string.diag_share), {
                        val report = buildString {
                            appendLine(versions)
                            appendLine(codecs)
                            entries.groupingBy { it.second }.eachCount().forEach { (problem, count) ->
                                appendLine("$count × " + appText(problem.label))
                            }
                        }
                        failed = runCatching {
                            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, report)
                            context.startActivity(Intent.createChooser(send, appText(R.string.diag_share)))
                        }.isFailure
                    })
                    if (failed) Text(appText(R.string.diag_no_share))
                }
                item { Text(appText(R.string.diag_decode) + "\n" + (codecs ?: "…")) }
                item { Text(appText(if (entries.isEmpty()) R.string.diag_empty else R.string.diag_log)) }
                if (entries.isNotEmpty()) item { PillButton(appText(R.string.diag_clear), log::clear) }
                items(entries) { (time, problem) ->
                    Text(java.text.DateFormat.getDateTimeInstance().format(java.util.Date(time)) + " · " + appText(problem.label))
                }
            }
        }
    }
}
