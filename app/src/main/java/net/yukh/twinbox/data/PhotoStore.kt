package net.yukh.twinbox.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.smb.SmbItem
import org.aomedia.avif.android.AvifDecoder

private val photoTimestamp = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
internal fun photoDate(ms: Long) = ms.takeIf { it != 0L }?.let {
    photoTimestamp.format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
}

// A scaled cloud rendition may lack the original EXIF and dimensions.
data class PhotoMetadata(val width: Int?, val height: Int?, val taken: String?, val camera: String?)

data class PhotoFile(val share: Share, val item: SmbItem, val original: PhotoMetadata? = null) {
    val ref get() = PhotoRef(share.id, item.path)
}

data class PhotoFrame(val file: PhotoFile, val image: Bitmap, val width: Int, val height: Int,
                      val taken: String?, val camera: String?)

internal suspend fun <T> tryPhoto(block: suspend () -> T): T? = try {
    block()
} catch (cancel: CancellationException) {
    throw cancel
} catch (_: Exception) {
    null
} catch (_: OutOfMemoryError) {
    null
}

class PhotoStore(
    cache: File,
    private val listing: suspend (Share, String) -> List<SmbItem> = SmbClient::list,
    private val stream: (PhotoFile) -> java.io.InputStream = { SmbClient.stream(it.share, it.item.path, 0) },
) {
    private val directory = File(cache, "photo-thumbnails")
    private val workers = Semaphore(2)
    @Volatile private var generation = 0

    @Synchronized fun clear() {
        generation++
        directory.deleteRecursively()
    }

    @Synchronized fun trim(mb: Int) {
        val files = directory.listFiles() ?: return
        var excess = files.sumOf { it.length() } - mb * 1024L * 1024L
        if (excess <= 0) return
        for (file in files.sortedBy { it.lastModified() }) {
            val size = file.length()
            if (file.delete()) excess -= size
            if (excess <= 0) break
        }
    }

    @Synchronized private fun writeThumbnail(file: File, image: Bitmap, mb: Int, ticket: Int) {
        if (generation != ticket || mb == 0) return
        directory.mkdirs()
        val tmp = File(directory, file.name + ".tmp")
        try {
            if (tmp.outputStream().use { image.compress(Bitmap.CompressFormat.JPEG, 83, it) }) tmp.renameTo(file)
        } finally {
            tmp.delete()
        }
        trim(mb)
    }

    suspend fun thumbnail(file: PhotoFile, mb: Int): Bitmap? = withContext(Dispatchers.IO) {
        val ticket = generation
        val key = "${file.ref.key}|${file.item.mtime}|${file.item.size}|${file.share.user}"
        val hash = MessageDigest.getInstance("SHA-256").digest(key.toByteArray())
        val target = File(directory, java.math.BigInteger(1, hash).toString(16) + ".jpg")
        if (mb > 0 && target.exists()) {
            tryPhoto { BitmapFactory.decodeFile(target.path) }?.let {
                target.setLastModified(System.currentTimeMillis())
                return@withContext it
            }
        }
        val bitmap = load(file, 224, 224)?.image ?: return@withContext null
        ensureActive()
        if (mb > 0) tryPhoto { writeThumbnail(target, bitmap, mb, ticket) }
        bitmap
    }

    private fun exif(stream: java.io.InputStream): ExifInterface? = runCatching {
        // Keep metadata reads bounded even for large containers.
        val header = ByteArray(256 * 1024)
        var count = 0
        while (count < header.size) {
            val n = stream.read(header, count, header.size - count)
            if (n <= 0) break
            count += n
        }
        ExifInterface(header.inputStream(0, count))
    }.getOrNull()

    private fun taken(meta: ExifInterface?) = meta?.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
        ?: meta?.getAttribute(ExifInterface.TAG_DATETIME_DIGITIZED)
        ?: meta?.getAttribute(ExifInterface.TAG_DATETIME)

    suspend fun collect(state: AppState, folder: PhotoRef?, album: List<PhotoRef>?, recursive: Boolean) =
        withContext(Dispatchers.IO) {
            val files = mutableListOf<PhotoFile>()
            val shares = state.shares.associateBy { it.id }
            // Android's picker already returned the capture date. Opening every cloud
            // item for EXIF just to sort the selection can download the whole gallery.
            val captures = mutableMapOf<String, Map<String, Long>>()
            fun photo(share: Share, item: SmbItem): PhotoFile {
                if (share.kind != ShareKind.GALLERY) return PhotoFile(share, item)
                val dates = captures.getOrPut(share.id) { share.picks.associate { it.name to it.takenMs } }
                val timestamp = photoDate(dates[item.name] ?: 0L)
                return PhotoFile(share, item, timestamp?.let { PhotoMetadata(null, null, it, null) })
            }
            if (album != null) {
                for ((dir, refs) in album.groupBy { PhotoRef(it.shareId, it.folder) }) {
                    ensureActive()
                    val share = shares[dir.shareId] ?: continue
                    val names = refs.map { it.path }.toSet()
                    val entries = tryPhoto { listing(share, dir.path) } ?: continue
                    entries.filter { it.isPhoto && it.path in names }.mapTo(files) { photo(share, it) }
                }
            } else if (folder != null) {
                shares[folder.shareId]?.let { share ->
                    val pending = ArrayDeque<String>()
                    pending.add(folder.path)
                    val seen = hashSetOf<String>()
                    while (pending.isNotEmpty()) {
                        ensureActive()
                        val path = pending.removeFirst()
                        if (!seen.add(path)) continue
                        val entries = tryPhoto { listing(share, path) } ?: continue
                        for (item in entries) {
                            if (item.isPhoto) files.add(photo(share, item))
                            if (recursive && item.isDir && item.path.length < 4096) pending.add(item.path)
                        }
                    }
                }
            }
            val name = compareBy<PhotoFile> { it.item.name.lowercase() }.thenBy { it.ref.key }
            when (state.photos.order) {
                PhotoOrder.NAME -> files.sortedWith(name)
                PhotoOrder.MODIFIED -> files.sortedWith(compareBy<PhotoFile> { it.item.mtime }.then(name))
                PhotoOrder.TAKEN -> {
                    val dates = files.associateWith { file ->
                        ensureActive()
                        val date = file.original?.taken ?: tryPhoto { stream(file).use { taken(exif(it)) } }
                        date?.replace('-', ':') // Compare ISO and EXIF dates in the same format.
                    }
                    files.sortedWith(compareBy<PhotoFile> { dates[it] ?: "\uffff" }.then(name))
                }
            }
        }

    suspend fun load(file: PhotoFile, width: Int, height: Int): PhotoFrame? = withContext(Dispatchers.IO) {
        workers.withPermit {
            tryPhoto {
                ensureActive()
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                val maxPixels = minOf(8_294_400L, Runtime.getRuntime().maxMemory() / 48)
                var w = 0
                var h = 0
                var meta: ExifInterface? = null
                fun sample(): Int {
                    require(w in 1..65535 && h in 1..65535)
                    var factor = 1
                    while (w.toLong() * h / factor / factor > maxPixels ||
                        maxOf(w, h) / factor > minOf(4096, 2 * maxOf(width, height))) factor *= 2
                    return factor
                }
                ensureActive()
                // Read bounds and metadata from a single bounded prefix, then rewind without reopening SMB.
                var bitmap = stream(file).buffered(64 * 1024).use { input ->
                    input.mark(512 * 1024)
                    meta = exif(input)
                    input.reset()
                    input.mark(512 * 1024)
                    BitmapFactory.decodeStream(input, null, options)
                    w = options.outWidth
                    h = options.outHeight
                    if (w <= 0 || h <= 0) return@use null
                    options.inJustDecodeBounds = false
                    options.inSampleSize = sample()
                    ensureActive()
                    if (runCatching { input.reset() }.isSuccess) BitmapFactory.decodeStream(input, null, options)
                    else stream(file).buffered().use { BitmapFactory.decodeStream(it, null, options) }
                }
                val rotated = meta?.rotationDegrees ?: 0
                // Old Android versions may not have a system AV1 image decoder.
                if (bitmap == null && file.item.name.endsWith(".avif", true)) {
                    require(file.item.size in 1..minOf(32L shl 20, Runtime.getRuntime().maxMemory() / 8))
                    val bytes = ByteBuffer.allocateDirect(file.item.size.toInt())
                    stream(file).use { input ->
                        val buf = ByteArray(65536)
                        while (bytes.hasRemaining()) {
                            ensureActive()
                            val n = input.read(buf, 0, minOf(buf.size, bytes.remaining()))
                            require(n > 0)
                            bytes.put(buf, 0, n)
                        }
                    }
                    bytes.rewind()
                    val info = AvifDecoder.Info()
                    require(AvifDecoder.getInfo(bytes, bytes.limit(), info))
                    w = info.width
                    h = info.height
                    val factor = sample()
                    require(w.toLong() * h < Runtime.getRuntime().maxMemory() / 6)
                    bitmap = Bitmap.createBitmap(maxOf(1, w / factor), maxOf(1, h / factor), Bitmap.Config.ARGB_8888)
                    require(AvifDecoder.decode(bytes, bytes.limit(), bitmap, 2))
                }
                val raw = requireNotNull(bitmap)
                val matrix = Matrix().apply {
                    if (meta?.isFlipped == true) postScale(-1f, 1f)
                    postRotate(rotated.toFloat())
                }
                val image = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
                val swap = rotated % 180 != 0
                val original = file.original
                val dimensions = original?.takeIf { it.width != null && it.height != null }
                PhotoFrame(file, image,
                    dimensions?.width ?: (if (swap) h else w),
                    dimensions?.height ?: (if (swap) w else h),
                    original?.taken ?: taken(meta),
                    original?.camera ?: meta?.getAttribute(ExifInterface.TAG_MODEL))
            }
        }
    }
}
