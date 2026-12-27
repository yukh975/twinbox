package net.yukh.twinbox.ui.settings

import android.content.Context
import android.text.Html
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import net.yukh.twinbox.R
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.TextMain
import net.yukh.twinbox.update.*
import java.io.IOException

private suspend fun history(context: Context, version: String?, path: String): Map<String, String> =
    withContext(Dispatchers.IO) {
        val local = context.resources.openRawResource(R.raw.release_history).bufferedReader().use {
            Json.decodeFromString<Map<String, String>>(it.readText())
        }
        if (version == null) return@withContext local
        local[version]?.let { return@withContext mapOf(version to it) }
        val cache = context.getSharedPreferences("release_notes", Context.MODE_PRIVATE)
        if (cache.getString(path, null) == version) {
            cache.getString("$path.body", null)?.let { return@withContext mapOf(version to it) }
        }
        val html = try {
            timedRead { readSite(path, 256 * 1024) }
        } catch (_: IOException) { return@withContext emptyMap() }
          catch (_: SecurityException) { return@withContext emptyMap() }
        val text = releaseLines(html, version).mapIndexed { index, line ->
            (if (index == 0) "" else "• ") + Html.fromHtml(line, Html.FROM_HTML_MODE_COMPACT).toString().trim()
        }.joinToString("\n\n")
        if (text.isBlank()) return@withContext emptyMap()
        cache.edit().putString(path, version).putString("$path.body", text).apply()
        mapOf(version to text)
    }

@Composable
internal fun ReleaseReader(version: String?) {
    val context = LocalContext.current
    val path = stringResource(R.string.notice_history_url).removePrefix(SITE_URL)
    val entries by produceState<Map<String,String>?>(null, version, path) {
        value = history(context, version, path)
    }
    ReadingScreen(stringResource(if (version == null) R.string.notice_archive else R.string.notice_history)) {
        if (entries.isNullOrEmpty()) {
            Text(stringResource(if (entries == null) R.string.notice_loading else R.string.notice_unavailable), color = TextMain)
        }
        entries?.forEach { (name, body) ->
            Text("Twinbox $name", Modifier.padding(top = 12.dp, bottom = 8.dp), color = Accent, fontSize = 19.sp)
            Text(body, color = TextMain, fontSize = 16.sp, lineHeight = 23.sp)
        }
    }
}
