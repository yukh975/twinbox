package net.yukh.twinbox.data

import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.OpenableColumns
import android.provider.MediaStore
import android.util.LruCache
import android.webkit.MimeTypeMap
import java.io.FileNotFoundException
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.isActive
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.net.RemoteFolder
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.SmbMediaInfo

/** Read-only local media and SMB use the same relative paths, playback and photo controls. */
class MediaFiles(private val context: Context) {
    private val resolver = context.contentResolver
    private val documents = LruCache<String, Uri>(1024)

    fun cached(share: Share, path: String) = if (share.local || share.extraProtocol) null else SmbClient.cached(share, path)

    suspend fun list(share: Share, path: String): List<SmbItem> {
        if (share.extraProtocol) return withContext(Dispatchers.IO) { RemoteFolder(share).list(path) }
        if (!share.local) return SmbClient.list(share, path)
        return withContext(Dispatchers.IO) {
            val items = when (share.kind) {
                ShareKind.GALLERY -> share.picks.map { SmbItem(it.name, it.name, false, it.size, it.modified) }
                ShareKind.TREE -> children(share, path).map { it.first }
                else -> error("Not a local source")
            }
            items.sortedWith(compareByDescending<SmbItem> { it.isDir }.thenBy { SmbClient.naturalKey(it.name) })
        }
    }

    private fun document(share: Share, path: String): Uri {
        if (share.kind == ShareKind.GALLERY) {
            val pick = share.picks.find { it.name == path } ?: throw FileNotFoundException()
            return Uri.parse(pick.uri)
        }
        check(share.kind == ShareKind.TREE)
        val root = Uri.parse(share.treeUri)
        if (path.isEmpty()) return DocumentsContract.buildDocumentUriUsingTree(root, DocumentsContract.getTreeDocumentId(root))
        documents.get(resumeKey(share.id, path))?.let { return it }
        // Document IDs are opaque. Rebuild paths after process death without guessing storage paths.
        var folder = ""
        var uri = document(share, "")
        for (name in path.split('/')) {
            val child = if (folder.isEmpty()) name else "$folder/$name"
            uri = documents.get(resumeKey(share.id, child))
                ?: children(share, folder, uri).firstOrNull { it.first.path == child }?.second
                ?: throw FileNotFoundException()
            folder = child
        }
        return uri
    }

    private fun children(share: Share, folder: String, parent: Uri = document(share, folder)): List<Pair<SmbItem, Uri>> {
        val query = DocumentsContract.buildChildDocumentsUriUsingTree(parent, DocumentsContract.getDocumentId(parent))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE,
            Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        val entries = mutableListOf<Pair<SmbItem, Uri>>()
        val names = mutableSetOf<String>()
        val cursor = resolver.query(query, columns, null, null, null) ?: throw FileNotFoundException()
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                val label = it.getString(1) ?: continue
                val mime = it.getString(2).orEmpty()
                val dir = mime == Document.MIME_TYPE_DIR
                if (label == "." || label == ".." || label.isBlank()) continue
                val name = uniqueName(if (dir) label else mediaName(label, mime), names)
                val path = if (folder.isEmpty()) name else "$folder/$name"
                val item = SmbItem(name, path, dir, it.getLong(3), it.getLong(4))
                if (!dir && !item.isPlayable && !item.isPhoto && !item.isSubtitle) continue
                val uri = DocumentsContract.buildDocumentUriUsingTree(parent, id)
                documents.put(resumeKey(share.id, path), uri)
                entries += item to uri
            }
        }
        return entries
    }

    fun length(share: Share, path: String): Long {
        if (share.extraProtocol) return RemoteFolder(share).length(path)
        if (!share.local) return SmbClient.file(share, path).length()
        val uri = document(share, path)
        // Only picker grants represent a stable item. Ordinary documents may change in place.
        if (share.kind == ShareKind.GALLERY && uri.authority == MediaStore.AUTHORITY && uri.pathSegments.firstOrNull() == "picker") {
            share.picks.firstOrNull { it.name == path && it.size > 0 }?.let { return it.size }
        }
        val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
        if (size >= 0) return size
        return resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            val i = it.getColumnIndex(OpenableColumns.SIZE)
            if (i >= 0 && it.moveToFirst() && !it.isNull(i)) it.getLong(i) else -1L
        } ?: -1L
    }

    fun stream(share: Share, path: String, start: Long): InputStream {
        if (share.extraProtocol) return RemoteFolder(share).stream(path, start)
        if (!share.local) return SmbClient.stream(share, path, start)
        val uri = document(share, path)
        val input = resolver.openInputStream(uri) ?: throw FileNotFoundException()
        try {
            var left = start
            while (left > 0) {
                val skipped = input.skip(left)
                if (skipped > 0) left -= skipped
                else if (input.read() < 0) throw java.io.EOFException() else left--
            }
            return input
        } catch (e: Throwable) {
            input.close()
            throw e
        }
    }

    /** One decoder, visible rows only. The stream has a read and seek budget for remote files. */
    internal suspend fun frame(share: Share, item: SmbItem): android.graphics.Bitmap? {
        if (!item.isVideo) return null
        if (!share.local && !share.extraProtocol) {
            val job = kotlin.coroutines.coroutineContext
            return SmbClient.withMediaSource(share, item) { source ->
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(source)
                    forFrames(retriever, job)
                } finally {
                    retriever.release()
                }
            }
        }
        return inspect(share, item, ::forFrames)
    }

    private suspend fun <T> inspect(share: Share, item: SmbItem, read: (MediaMetadataRetriever, kotlin.coroutines.CoroutineContext) -> T?): T? {
        val job = kotlin.coroutines.coroutineContext
        val retriever = MediaMetadataRetriever()
        var input: java.io.InputStream? = null
        try {
            if (share.local) retriever.setDataSource(context, document(share, item.path))
            else {
                if (item.size <= 0L) return null
                retriever.setDataSource(object : android.media.MediaDataSource() {
                    private var cursor = -1L
                    private var budget = 2 * 1024 * 1024
                    private var opens = 5
                    override fun getSize() = item.size
                    override fun close() { input?.close(); input = null }
                    @Synchronized override fun readAt(pos: Long, bytes: ByteArray, offset: Int, count: Int): Int {
                        if (pos !in 0 until item.size || budget <= 0 || !job.isActive) return -1
                        if (pos != cursor) {
                            if (opens-- <= 0) return -1
                            close()
                            input = stream(share, item.path, pos)
                            cursor = pos
                        }
                        val n = input?.read(bytes, offset, minOf(budget, count, 65536)) ?: -1
                        if (n > 0) { cursor += n; budget -= n }
                        return n
                    }
                })
            }
            return read(retriever, job)
        } finally {
            try { retriever.release() } finally { input?.close() }
        }
    }

    internal fun forFrames(retriever: MediaMetadataRetriever, job: kotlin.coroutines.CoroutineContext): android.graphics.Bitmap? {
        val canScale = android.os.Build.VERSION.SDK_INT >= 27
        if (!canScale) {
            val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toLongOrNull() ?: return null
            val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toLongOrNull() ?: return null
            if (width * height > 1920L * 1080) return null
        }
        // Prefer a keyframe just past the opening fade. Some extractors reject out-of-range times.
        for (us in longArrayOf(2_000_000, 0, 8_000_000, 20_000_000)) {
            job.ensureActive()
            val frame = try {
                if (android.os.Build.VERSION.SDK_INT >= 27) {
                    retriever.getScaledFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 160, 90)
                } else {
                    retriever.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)?.let { full ->
                        android.graphics.Bitmap.createScaledBitmap(full, 160, 90, true).also { if (it !== full) full.recycle() }
                    }
                }
            } catch (_: RuntimeException) {
                job.ensureActive()
                null
            } ?: continue
            var dark = 255
            var bright = 0
            for (y in 0 until frame.height step 6) for (x in 0 until frame.width step 6) {
                val c = frame.getPixel(x, y)
                val l = (android.graphics.Color.red(c) + 2 * android.graphics.Color.green(c) + android.graphics.Color.blue(c)) / 4
                dark = minOf(dark, l)
                bright = maxOf(bright, l)
            }
            if (bright - dark >= 10 && bright >= 16) return frame
            frame.recycle()
        }
        return null
    }

    suspend fun mediaInfo(share: Share, item: SmbItem): SmbMediaInfo? {
        if (!share.local && !share.extraProtocol) return SmbClient.mediaInfo(share, item)
        return withContext(Dispatchers.IO) {
            inspect(share, item) { retriever, _ ->
                SmbMediaInfo(
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull(),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull(),
                    retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull(),
                )
            }
        }
    }

    fun tree(uri: Uri): Share {
        val id = DocumentsContract.getTreeDocumentId(uri)
        val root = DocumentsContract.buildDocumentUriUsingTree(uri, id)
        val name = resolver.query(root, arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: throw FileNotFoundException()
        val share = Share("tree-" + UUID.nameUUIDFromBytes(uri.toString().toByteArray()), name, "",
            kind = ShareKind.TREE, treeUri = uri.toString())
        persist(uri)
        return share
    }

    suspend fun gallery(existing: Share?, selection: List<Uri>): Share {
        val picks = existing?.picks.orEmpty().associateBy { it.uri }.toMutableMap()
        val names = picks.values.mapTo(mutableSetOf()) { it.name }
        for (uri in selection.distinct()) {
            kotlin.coroutines.coroutineContext.ensureActive()
            val previous = picks[uri.toString()]
            val pick = resolver.query(uri, null, null, null, null)?.use {
                if (!it.moveToFirst()) throw FileNotFoundException()
                fun column(key: String) = it.getColumnIndex(key).takeIf { i -> i >= 0 && !it.isNull(i) }
                val label = column(OpenableColumns.DISPLAY_NAME)?.let(it::getString)?.takeIf(String::isNotBlank) ?: "media"
                fun number(key: String) = column(key)?.let(it::getLong)
                val captured = number(MediaStore.MediaColumns.DATE_TAKEN) ?: previous?.takenMs ?: 0L
                val modified = number(Document.COLUMN_LAST_MODIFIED)
                    ?: number(MediaStore.MediaColumns.DATE_MODIFIED)?.times(1000)
                    ?: captured.takeIf { it != 0L } ?: previous?.modified ?: 0
                val name = previous?.name ?: uniqueName(mediaName(label, resolver.getType(uri).orEmpty()), names)
                val item = SmbItem(name, name, false)
                require(item.isPhoto || item.isVideo)
                LocalPick(uri.toString(), name, number(OpenableColumns.SIZE) ?: 0, modified, captured)
            } ?: throw FileNotFoundException()
            picks[pick.uri] = pick
        }
        val added = mutableListOf<Uri>()
        try {
            for (uri in selection.distinct()) {
                persist(uri)
                if (existing?.picks?.none { it.uri == uri.toString() } != false) added += uri
            }
        } catch (e: Exception) {
            added.forEach(::release)
            throw e
        }
        return Share("device-gallery", appText(R.string.device_gallery), "", kind = ShareKind.GALLERY, picks = picks.values.toList())
    }

    private fun persist(uri: Uri) {
        require(uri.scheme == "content")
        resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    private fun release(uri: Uri) {
        runCatching { resolver.releasePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    fun forget(share: Share) {
        if (share.treeUri.isNotEmpty()) release(Uri.parse(share.treeUri))
        share.picks.forEach { release(Uri.parse(it.uri)) }
        documents.evictAll()
    }

    internal fun mediaName(label: String, mime: String): String {
        val item = SmbItem(label, label, false)
        if (item.isPhoto || item.isPlayable) return label
        val ext = when (val type = mime.substringBefore(';').trim().lowercase()) {
            "video/mp4" -> "mp4"
            "image/jpeg" -> "jpg"
            "video/quicktime" -> "mov"
            else -> MimeTypeMap.getSingleton().getExtensionFromMimeType(type)
        }
        return if (ext.isNullOrBlank()) label else "$label.$ext"
    }
}

internal fun uniqueName(label: String, names: MutableSet<String>): String {
    val name = label.replace('/', '_').replace('\\', '_').replace('|', '_')
    val base = name.substringBeforeLast('.')
    val suffix = name.removePrefix(base)
    var candidate = name
    var index = 2
    while (!names.add(candidate)) candidate = "$base (${index++})$suffix"
    return candidate
}
