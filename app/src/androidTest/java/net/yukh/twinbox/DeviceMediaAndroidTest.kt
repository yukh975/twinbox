package net.yukh.twinbox

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import org.junit.Test

class DeviceMediaAndroidTest {
    @Test fun cloudMetadataAndStream() {
        val media = MediaFiles(InstrumentationRegistry.getInstrumentation().targetContext)
        check(media.mediaName("media", "video/mp4") == "media.mp4")
        check(media.mediaName("media", "image/jpeg") == "media.jpg")
        val proxy = net.yukh.twinbox.net.SmbProxy()
        val bytes = ByteArray(180000) { it.toByte() }
        val url = proxy.urlFor("video.mp4", { -1L }) { offset ->
            check(offset == 0L)
            bytes.inputStream()
        }
        try {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.readTimeout = 5000
            conn.setRequestProperty("Range", "bytes=0-")
            check(conn.responseCode == 200)
            check(conn.contentLength == -1)
            conn.inputStream.use { check(it.readBytes().contentEquals(bytes)) }
        } finally { proxy.clear() }
    }

    @Test @SdkSuppress(minSdkVersion = 29)
    fun selectedPhotoSupportsSeekAndSlideshow() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val resolver = context.contentResolver
        val bytes = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(64, 48, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, this)
        }.toByteArray()
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "Twinbox-test.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
        try {
            checkNotNull(resolver.openOutputStream(uri)).use { it.write(bytes) }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            val pick = LocalPick(uri.toString(), "test.png", bytes.size.toLong())
            val share = Share("test-gallery", "Gallery", "", kind = ShareKind.GALLERY, picks = listOf(pick))
            val media = MediaFiles(context)
            check(media.length(share, pick.name) == pick.size)
            media.stream(share, pick.name, 9).use { check(it.readBytes().contentEquals(bytes.copyOfRange(9, bytes.size))) }
            val photos = PhotoStore(context.cacheDir.resolve("local-test"), media::list) {
                media.stream(it.share, it.item.path, 0)
            }
            runBlocking {
                val state = AppState(shares = listOf(share))
                val files = photos.collect(state, PhotoRef(share.id, ""), null, true)
                check(photos.collect(state, null, listOf(files.single().ref), false) == files)
                val frame = checkNotNull(photos.load(files.single(), 100, 100))
                check(frame.width == 64 && frame.height == 48)
            }
        } finally {
            resolver.delete(uri, null, null)
        }
    }
}
