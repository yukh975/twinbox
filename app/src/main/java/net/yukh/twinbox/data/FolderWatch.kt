package net.yukh.twinbox.data

import net.yukh.twinbox.smb.SmbItem

/** A listing proves completion only if every playable file and subfolder is complete.
 * Never infer completion from a non-empty history alone. No SMB calls in state updates.
 */
internal fun AppState.withFolderWatch(
    shareId: String,
    folder: String,
    entries: List<SmbItem>,
    cached: (String) -> List<SmbItem>? = { null },
): AppState {
    var path = folder
    var children = entries
    var marks = watched
    while (path.isNotEmpty()) {
        val key = resumeKey(shareId, path)
        var hasMedia = false
        val complete = children.all { child ->
            if (!child.isDir && !child.isPlayable) return@all true
            hasMedia = true
            val childKey = resumeKey(shareId, child.path)
            childKey in marks && childKey !in resume
        }
        // An empty or photo-only folder cannot earn a check automatically.
        if (!hasMedia) break
        if (!complete) {
            if (key in marks || marks.any { key.startsWith("$it/") }) {
                marks = marks.filterNotTo(mutableSetOf()) { it == key || key.startsWith("$it/") }
            }
            break
        }
        if (key !in marks) marks = marks + key
        path = path.substringBeforeLast('/', "")
        if (path.isEmpty()) break
        children = cached(path) ?: break
    }
    return if (marks === watched) this else copy(watched = marks)
}

// For pre-fix history only inspect children with direct marks, never walk a share recursively.
internal fun AppState.foldersWithHistory(shareId: String, path: String): Set<String> {
    val prefix = resumeKey(shareId, if (path.isEmpty()) "" else "$path/")
    val folders = mutableSetOf<String>()
    for (key in watched) {
        if (!key.startsWith(prefix)) continue
        val split = key.indexOf('/', prefix.length)
        if (split < 0 || key.indexOf('/', split + 1) >= 0) continue
        folders.add(key.substring(shareId.length + 1, split))
    }
    return folders
}
