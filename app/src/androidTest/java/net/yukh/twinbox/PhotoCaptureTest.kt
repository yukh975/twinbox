package net.yukh.twinbox

import android.graphics.Bitmap
import androidx.exifinterface.media.ExifInterface
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.orderedBy
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCaptureTest {
    @Test fun folderAndViewerShareCaptureOrderAndFallback() = runBlocking {
        val cache = InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val image = File.createTempFile("capture", ".jpg", cache)
        try {
            val bitmap = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
            image.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
            bitmap.recycle()
            val plain = image.readBytes()
            val metadata = ExifInterface(image.absolutePath)
            metadata.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, "2019:03:02 15:20:00")
            metadata.setAttribute(ExifInterface.TAG_DATETIME, "2026:01:01 12:12:12")
            metadata.setLatLong(48.125, -1.25)
            metadata.saveAttributes()
            val share = Share("test", "host", "Pictures")
            val items = listOf(SmbItem("a.jpg", "a.jpg", false, 230, 1600000000000L),
                SmbItem("b.jpg", "b.jpg", false, 240, 1700000000000L),
                SmbItem("sub", "sub", true), SmbItem("video.mp4", "video.mp4", false))
            var reads = 0
            val store = PhotoStore(cache, { _, _ -> items }) {
                check(it.item.isPhoto)
                reads++
                if (it.item.name == "a.jpg") plain.inputStream() else image.inputStream()
            }
            val times = store.captureTimes(share, items)
            assertEquals(listOf("sub", "b.jpg", "a.jpg", "video.mp4"),
                items.orderedBy(SmbOrder.TAKEN, times).map { it.path })
            val folder = PhotoRef(share.id, "")
            val state = AppState(shares = listOf(share),
                folderLayouts = mapOf(folder.key to FolderLayout(order = SmbOrder.TAKEN)))
            assertEquals(listOf("b.jpg", "a.jpg"), store.collect(state, folder, null, false).map { it.item.name })
            assertEquals(2, reads)
            store.captureTimes(share, listOf(items.first().copy(size = 231)))
            assertEquals(3, reads)
            val frame = checkNotNull(store.load(PhotoFile(share, items[1]), 16, 16))
            assertEquals("48.1250°, -1.2500°", frame.coordinates)
            assertEquals(null, frame.place)
            assertEquals("2 марта 2019, 15:20:00", photoStamp(frame.taken)?.display(java.util.Locale.forLanguageTag("ru")))
            assertEquals(null, store.load(PhotoFile(share, items[0]), 16, 16)?.coordinates)
        } finally {
            image.delete()
        }
    }
}

internal fun captureImage(cache: File, stamp: String, gps: Boolean = false, xmp: Boolean = false): ByteArray {
    val file = File.createTempFile("taken", ".jpg", cache)
    try {
        val bitmap = Bitmap.createBitmap(12, 12, Bitmap.Config.ARGB_8888)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
        bitmap.recycle()
        val meta = ExifInterface(file.path)
        meta.setAttribute(ExifInterface.TAG_DATETIME_ORIGINAL, stamp)
        if (gps) meta.setLatLong(48.125, -1.25)
        if (xmp) meta.setAttribute(ExifInterface.TAG_XMP, """
            <x:xmpmeta xmlns:x="adobe:ns:meta/">
              <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                <rdf:Description xmlns:ps="http://ns.adobe.com/photoshop/1.0/" ps:City="Paris">
                  <ps:Country>France</ps:Country>
                </rdf:Description>
              </rdf:RDF>
            </x:xmpmeta>
        """.trimIndent())
        meta.saveAttributes()
        return file.readBytes()
    } finally {
        file.delete()
    }
}
