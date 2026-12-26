package net.yukh.twinbox.smb

import net.yukh.twinbox.net.legacyAudioExtensions
import net.yukh.twinbox.net.legacyVideoExtensions
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.media.MediaDataSource
import android.media.MediaMetadataRetriever
import android.media.MediaExtractor
import android.media.MediaFormat
import jcifs.CIFSContext
import jcifs.config.PropertyConfiguration
import jcifs.context.BaseContext
import jcifs.smb.NtlmPasswordAuthenticator
import jcifs.smb.SmbFile
import jcifs.smb.SmbException
import jcifs.smb.NtStatus
import java.io.FileNotFoundException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.SmbOrder
import java.io.InputStream
import java.io.IOException
import java.util.Properties

// Never treat a disconnected server, missing share or denied access as a deleted folder.
internal fun Throwable.isMissingDirectory(): Boolean =
    generateSequence(this) { it.cause }.take(8).any { error ->
        error is FileNotFoundException || error is SmbException && when (error.ntStatus) {
            NtStatus.NT_STATUS_NO_SUCH_FILE, NtStatus.NT_STATUS_OBJECT_NAME_NOT_FOUND,
            NtStatus.NT_STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.NT_STATUS_NOT_A_DIRECTORY -> true
            else -> false
        }
    }

// SmbClient already returns natural name order. Stable sorting preserves it for ties.
internal fun List<SmbItem>.orderedBy(order: SmbOrder): List<SmbItem> =
    when (order) {
        SmbOrder.NAME -> this
        SmbOrder.DATE -> sortedWith(compareByDescending<SmbItem> { it.isDir }.thenByDescending { it.mtime })
        SmbOrder.SIZE -> sortedWith(compareByDescending<SmbItem> { it.isDir }.thenByDescending { it.size })
    }

data class SmbItem(
    val name: String,
    val path: String,
    val isDir: Boolean,
    val size: Long = 0,
    val mtime: Long = 0,
) {
    private val ext: String get() = name.substringAfterLast('.', "").lowercase()
    val isVideo: Boolean get() = !isDir && ext in VIDEO_EXT
    val isAudio: Boolean get() = !isDir && ext in AUDIO_EXT
    val isPhoto: Boolean get() = !isDir && ext in PHOTO_EXT
    val isPlayable: Boolean get() = isVideo || isAudio

    companion object {
        val PHOTO_EXT = setOf("jpg", "jpeg", "jpe", "png", "webp", "heic", "heif", "avif", "bmp", "gif")
        val VIDEO_EXT = setOf("mkv", "mp4", "m4v", "mov", "ts", "m2ts", "webm", "flv", "iso") + legacyVideoExtensions
        val AUDIO_EXT = setOf("mp3", "flac", "aac", "m4a", "ogg", "opus", "wav") + legacyAudioExtensions
    }
}

data class SmbMediaInfo(val durationMs: Long?, val width: Int?, val height: Int?)

/**
 * SMB-клиент на jcifs-ng: один общий CIFS-контекст (пул соединений, NTLM,
 * SMB1..SMB3.1.1). Авторизация — отдельным NtlmPasswordAuthenticator, в URL
 * пароль не попадает, поэтому спецсимволы в пароле ничего не ломают.
 */
object SmbClient {

    private val baseContext: CIFSContext by lazy {
        val props = Properties().apply {
            setProperty("jcifs.smb.client.minVersion", "SMB1")
            setProperty("jcifs.smb.client.maxVersion", "SMB311")
            setProperty("jcifs.smb.client.responseTimeout", "45000")
            setProperty("jcifs.smb.client.soTimeout", "45000")
            setProperty("jcifs.netbios.cachePolicy", "600")
            setProperty("jcifs.resolveOrder", "DNS,BCAST,LMHOSTS,WINS")
            setProperty("jcifs.smb.client.dfs.disabled", "false")
            // Атрибуты из листинга живут 5 с по умолчанию: в большой папке на медленном NAS
            // они истекают до разбора, и length()/isDirectory идут на сервер за каждым файлом.
            setProperty("jcifs.smb.client.attrExpirationPeriod", "120000")
        }
        BaseContext(PropertyConfiguration(props))
    }

    private val ctxCache = HashMap<String, CIFSContext>()

    @Synchronized
    private fun ctxFor(host: String, domain: String, user: String, password: String): CIFSContext {
        if (user.isBlank()) return baseContext
        val key = "$host|$domain|$user|$password"
        return ctxCache.getOrPut(key) {
            baseContext.withCredentials(NtlmPasswordAuthenticator(domain, user, password))
        }
    }

    private fun ctxFor(share: Share) = ctxFor(share.host, share.domain, share.user, share.password)

    // Без %-кодирования: jcifs отдаёт серверу путь как есть, и «TV%20Shows» не находится.
    private fun url(share: Share, path: String, dir: Boolean): String {
        require(!share.local)
        val base = "smb://${share.host}/${share.share}/"
        val p = path.trim('/')
        return if (dir && p.isNotEmpty()) "$base$p/" else base + p
    }

    fun dirFile(share: Share, path: String): SmbFile = SmbFile(url(share, path, dir = true), ctxFor(share))

    fun file(share: Share, path: String): SmbFile = SmbFile(url(share, path, dir = false), ctxFor(share))

    /**
     * Поток файла с нужной позиции — для HTTP-моста. jcifs-ng с беззнаковым
     * диапазоном (0..длина-1) читает по SMB2 offset и seek ~20-40 мс даже в середину
     * 2,5-ГБ MKV (замер на живом сервере), поэтому перемотка не перекачивает файл
     * сначала.
     */
    fun stream(share: Share, path: String, start: Long): InputStream {
        val f = file(share, path)
        if (start <= 0) return f.openInputStream()
        val length = f.length()
        if (start >= length) return java.io.ByteArrayInputStream(ByteArray(0))
        val raf = jcifs.smb.SmbRandomAccessFile(f, "r")
        raf.seek(start)   // SMB2 offset — без перекачки с начала (замер: ~20-40 мс)
        return RandomAccessFileInputStream(raf, length)
    }

    private val dirCache = object : LinkedHashMap<String, List<SmbItem>>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<SmbItem>>) = size > 300
    }

    @Synchronized
    fun clearForRestore() {
        synchronized(dirCache) { dirCache.clear() }
        ctxCache.clear()
    }

    private fun dirKey(share: Share, path: String) = share.id + "|" + path.trim('/')

    fun cached(share: Share, path: String): List<SmbItem>? = synchronized(dirCache) { dirCache[dirKey(share, path)] }

    /** Список каталога. path пустой — корень шары. */
    suspend fun list(share: Share, path: String): List<SmbItem> = withContext(Dispatchers.IO) {
        val files = try {
            dirFile(share, path).use { directory ->
                val entries = directory.listFiles()
                // Some servers return an empty enumeration for a vanished directory.
                if (entries.isEmpty() && path.isNotEmpty() && !directory.exists()) throw FileNotFoundException()
                entries
            }
        } catch (error: IOException) {
            val key = dirKey(share, path)
            synchronized(dirCache) {
                dirCache.keys.removeAll { it == key || it.startsWith("$key/") }
                if (path.isNotEmpty()) dirCache.remove(dirKey(share, path.substringBeforeLast('/', "")))
            }
            throw error
        }
        val items = files.mapNotNull { f ->
            runCatching {
                val name = f.name.trimEnd('/')
                if (name == "." || name == "..") {
                    null
                } else {
                    SmbItem(
                        name = name,
                        path = path.trim('/').let { if (it.isEmpty()) name else "$it/$name" },
                        isDir = f.isDirectory,
                        size = if (f.isDirectory) 0 else f.length(),
                        mtime = runCatching { f.lastModified() }.getOrDefault(0),
                    )
                }
            }.getOrNull()
        }
        items.sortedWith(compareByDescending<SmbItem> { it.isDir }.thenBy { naturalKey(it.name) })
            .also { synchronized(dirCache) { dirCache[dirKey(share, path)] = it } }
    }

    suspend fun watchableTree(
        share: Share, root: SmbItem,
        listing: suspend (Share, String) -> List<SmbItem> = ::list,
    ): Set<String> {
        val paths = mutableSetOf(root.path)
        val folders = ArrayDeque(listOf(root.path))
        while (folders.isNotEmpty()) {
            val folder = folders.removeLast()
            check(folder.count { it == '/' } - root.path.count { it == '/' } < 64) {
                appText(R.string.folders_are_nested_too_deeply)
            }
            for (item in listing(share, folder)) {
                if ((item.isDir || item.isPlayable) && paths.add(item.path) && item.isDir) {
                    folders.addLast(item.path)
                }
            }
        }
        return paths
    }

    /** Читаем только данные контейнера по смещениям. Полный файл на устройство не копируется. */
    suspend fun mediaInfo(share: Share, item: SmbItem): SmbMediaInfo? = withContext(Dispatchers.IO) {
        val jobContext = coroutineContext
        val remote = file(share, item.path)
        try {
            val handle = jcifs.smb.SmbRandomAccessFile(remote, "r")
            try {
                val retriever = MediaMetadataRetriever()
                try {
                    val source = object : MediaDataSource() {
                        private val length = item.size.takeIf { it > 0 } ?: handle.length()
                        private val block = ByteArray(64 * 1024)
                        private var blockStart = -1L
                        private var blockSize = 0
                        private var remaining = 4 * 1024 * 1024

                        override fun getSize() = length

                        @Synchronized
                        override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
                            if (size == 0) return 0
                            if (!jobContext.isActive || position < 0 || position >= length) return -1
                            if (position < blockStart || position >= blockStart + blockSize) {
                                if (remaining <= 0) throw IOException(appText(R.string.file_metadata_read_limit_exceeded))
                                handle.seek(position)
                                val bytes = minOf(block.size.toLong(), remaining.toLong(), length - position).toInt()
                                blockSize = handle.read(block, 0, bytes)
                                if (blockSize <= 0) return -1
                                remaining -= blockSize
                                blockStart = position
                            }
                            val start = (position - blockStart).toInt()
                            val count = minOf(size, blockSize - start)
                            block.copyInto(buffer, offset, start, start + count)
                            return count
                        }

                        override fun close() = Unit
                    }
                    val info = runCatching {
                        retriever.setDataSource(source)
                        SmbMediaInfo(
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()?.takeIf { it > 0 },
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull()?.takeIf { it > 0 },
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull()?.takeIf { it > 0 },
                        )
                    }.getOrNull()
                    if (info?.durationMs != null && (!item.isVideo || info.width != null && info.height != null)) {
                        info
                    } else {
                        runCatching { trackInfo(source, info) }.getOrNull() ?: info
                    }
                } finally {
                    retriever.release()
                }
            } finally {
                handle.close()
            }
        } finally {
            remote.close()
        }
    }

    private fun trackInfo(source: MediaDataSource, existing: SmbMediaInfo?): SmbMediaInfo {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(source)
            var duration = existing?.durationMs
            var width = existing?.width
            var height = existing?.height
            for (i in 0 until extractor.trackCount) {
                val track = extractor.getTrackFormat(i)
                if (track.containsKey(MediaFormat.KEY_DURATION)) {
                    val ms = track.getLong(MediaFormat.KEY_DURATION) / 1000
                    if (ms > (duration ?: 0)) duration = ms
                }
                if (track.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true &&
                    track.containsKey(MediaFormat.KEY_WIDTH) && track.containsKey(MediaFormat.KEY_HEIGHT)) {
                    width = track.getInteger(MediaFormat.KEY_WIDTH)
                    height = track.getInteger(MediaFormat.KEY_HEIGHT)
                }
            }
            return SmbMediaInfo(duration, width, height)
        } finally {
            extractor.release()
        }
    }

    /** Папка удаляется вместе с содержимым: jcifs обходит её сам. */
    suspend fun delete(share: Share, item: SmbItem) = withContext(Dispatchers.IO) {
        (if (item.isDir) dirFile(share, item.path) else file(share, item.path)).delete()
        val parent = dirKey(share, item.path.substringBeforeLast('/', ""))
        val self = dirKey(share, item.path)
        synchronized(dirCache) {
            dirCache[parent]?.let { dirCache[parent] = it - item }
            dirCache.keys.removeAll { it == self || it.startsWith("$self/") }
        }
    }

    /**
     * Шары сервера (как дерево «Сеть» в Kodi): общие папки, отсортированные
     * по имени; служебные ($-шары) — в конце. Гостевой вход — без учётных данных.
     */
    suspend fun listShares(host: String, domain: String, user: String, password: String): List<String> =
        withContext(Dispatchers.IO) {
            val ctx = ctxFor(host.trim(), domain, user, password)
            SmbFile("smb://${host.trim().trim('/', ' ')}/", ctx).listFiles()
                .map { it.name.trimEnd('/') }
                .filter { it.isNotBlank() && it != "." && it != ".." }
                .distinct()
                .sortedWith(compareBy({ it.endsWith("$") }, { naturalKey(it) }))
        }

    suspend fun listShares(server: net.yukh.twinbox.data.Server): List<String> =
        listShares(server.host, server.domain, server.user, server.password)

    /** InputStream поверх SmbRandomAccessFile (свободный seek уже сделан при открытии). */
    private class RandomAccessFileInputStream(
        private val raf: jcifs.smb.SmbRandomAccessFile,
        private val limit: Long,
        private val pos: Long = 0L,
    ) : java.io.InputStream() {
        private var position = pos
        override fun read(): Int {
            if (position >= limit) return -1
            val b = raf.read()
            if (b >= 0) position++
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            if (position >= limit) return -1
            val want = minOf(len.toLong(), limit - position).toInt()
            val n = raf.read(b, off, want)
            if (n > 0) position += n
            return n
        }
        override fun available(): Int = (limit - position).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        override fun close() = raf.close()
    }

    internal fun naturalKey(s: String): String =
        s.lowercase().replace(Regex("(\\d+)")) { "\u0000" + it.value.padStart(8, '0') }
}
