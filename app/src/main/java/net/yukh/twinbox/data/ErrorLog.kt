package net.yukh.twinbox.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import net.yukh.twinbox.R

internal enum class Problem(val label: Int) {
    FILE(R.string.diag_file), LIVE(R.string.diag_live), FOLDER(R.string.diag_folder),
    PLAYLIST(R.string.diag_playlist), GUIDE(R.string.diag_guide), STORAGE(R.string.diag_storage),
    BACKUP(R.string.diag_backup)
}

// No paths, requests, exception text or account data can enter this log.
internal class ErrorLog(context: Context) {
    private val storage = context.getSharedPreferences("player-events", Context.MODE_PRIVATE)
    private val entries = MutableStateFlow(storage.getString("events", "").orEmpty().lines().take(40).mapNotNull {
        val time = it.substringBefore(' ').toLongOrNull() ?: return@mapNotNull null
        val problem = Problem.entries.find { p -> p.name == it.substringAfter(' ') } ?: return@mapNotNull null
        time to problem
    })
    val events = entries.asStateFlow()

    @Synchronized fun record(problem: Problem) {
        val now = System.currentTimeMillis()
        val last = entries.value.firstOrNull()
        if (last?.second == problem && now - last.first in 0L..3000L) return
        entries.value = listOf(now to problem) + entries.value.take(39)
        storage.edit().putString("events", entries.value.joinToString("\n") { "${it.first} ${it.second.name}" }).apply()
    }

    @Synchronized fun clear() {
        entries.value = emptyList()
        storage.edit().remove("events").apply()
    }
}
