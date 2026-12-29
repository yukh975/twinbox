package net.yukh.twinbox.data

import android.graphics.Bitmap
import java.io.File
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One local JPEG. A late PixelCopy callback must never resurrect a discarded card. */
internal class ResumePreviewCache(cacheDir: File, private val scope: CoroutineScope, initial: ResumeCard?) {
    private val directory = File(cacheDir, "resume-preview")
    private val lock = Mutex()
    private val available = MutableStateFlow<File?>(null)
    val file = available.asStateFlow()
    @Volatile private var selected: ResumeCard? = null

    init { select(initial) }

    suspend fun bytes() = lock.withLock { directory.listFiles()?.sumOf { it.length() } ?: 0L }

    suspend fun clear() = lock.withLock {
        directory.listFiles()?.forEach { check(it.delete() || !it.exists()) }
        available.value = null
    }

    @Synchronized
    fun select(card: ResumeCard?) {
        selected = card
        available.value = null
        scope.launch(Dispatchers.IO) {
            lock.withLock {
                if (selected != card) return@withLock
                val keep = card?.let { File(directory, "${it.id}.jpg") }
                directory.listFiles()?.forEach { if (it != keep) it.delete() }
                publish(card, keep)
            }
        }
    }

    @Synchronized
    private fun publish(card: ResumeCard?, path: File?) {
        if (selected == card) available.value = path?.takeIf { it.isFile }
    }

    fun save(card: ResumeCard, bitmap: Bitmap) = scope.launch(Dispatchers.IO) {
        try {
            lock.withLock {
                if (selected != card) return@withLock
                directory.mkdirs()
                val tmp = File(directory, "frame.tmp")
                val dest = File(directory, "${card.id}.jpg")
                try {
                    val ok = tmp.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                    if (ok && selected == card && tmp.renameTo(dest)) publish(card, dest)
                } catch (_: IOException) {
                    // Low storage or cache eviction must not affect the saved playback position.
                } finally {
                    tmp.delete()
                }
            }
        } finally {
            bitmap.recycle()
        }
    }
}
