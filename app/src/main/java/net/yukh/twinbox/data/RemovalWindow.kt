package net.yukh.twinbox.data

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

// Keep a single in-memory action. Never restore an entire settings snapshot or a deleted file.
internal class RemovedItem(val file: Boolean = false, val restore: (AppState) -> AppState)

internal fun <T> undoList(old: List<T>, after: List<T>, read: (AppState) -> List<T>,
    write: AppState.(List<T>) -> AppState) = RemovedItem { st ->
    if (read(st) == after) st.write(old) else st
}

internal fun AppState.undoHistory(item: StorageItem): RemovedItem {
    if (item == StorageItem.CHANNEL_HISTORY) {
        val recent = recentChannels
        val last = lastChannelKey
        return RemovedItem { st ->
            if (st.recentChannels.isEmpty() && st.lastChannelKey == null)
                st.copy(recentChannels = recent, lastChannelKey = last) else st
        }
    }
    require(item == StorageItem.FILE_HISTORY)
    val positions = resume
    val seen = watched
    val card = resumeCard
    return RemovedItem(file = true) { st ->
        if (st.resume.isEmpty() && st.watched.isEmpty() && st.resumeCard == null)
            st.copy(resume = positions, watched = seen, resumeCard = card, viewedAt = viewedAt, dismissedVideos = dismissedVideos) else st
    }
}

internal class RemovalWindow(private val scope: CoroutineScope) {
    private val current = MutableStateFlow<RemovedItem?>(null)
    val pending = current.asStateFlow()
    private var expiry: Job? = null

    @Synchronized fun offer(action: RemovedItem) {
        expiry?.cancel()
        current.value = action
        expiry = scope.launch {
            delay(15_000)
            current.compareAndSet(action, null)
        }
    }

    @Synchronized fun consume(action: RemovedItem): Boolean {
        if (!current.compareAndSet(action, null)) return false
        expiry?.cancel()
        return true
    }

    @Synchronized fun clear() {
        expiry?.cancel()
        current.value = null
    }
}
