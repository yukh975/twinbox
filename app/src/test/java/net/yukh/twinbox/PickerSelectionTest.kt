package net.yukh.twinbox

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import net.yukh.twinbox.data.PhotoOrder
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.google.PickedFile
import net.yukh.twinbox.google.pickedFile
import net.yukh.twinbox.ui.device.PickerSelection
import net.yukh.twinbox.ui.player.VideoQueue
import org.junit.Assert.*
import org.junit.Test

class PickerSelectionTest {
    private val mixed = listOf(
        PickedFile("clip10.mp4", "", true, 10, true),
        PickedFile("b.jpg", "", false, 50, true),
        PickedFile("clip1.mp4", "", true, 4, false),
        PickedFile("a.jpg", "", false, 100, true),
        PickedFile("clip2.mp4", "", true, 7, true),
        PickedFile("c.jpg", "", false, 0, true),
    )
    private fun select(photos: PhotoOrder = PhotoOrder.NAME, videos: SmbOrder = SmbOrder.NAME) =
        PickerSelection(mixed, "cloud", photos, videos)

    @Test fun mixedSlidesUsePhotoOrderAndOnlyReadyClips() {
        val dated = select(PhotoOrder.TAKEN).slides
        assertEquals(listOf("4", "0", "1", "3", "5"), dated.map { it.ref.path })
        assertEquals(listOf("a.jpg", "b.jpg", "c.jpg", "clip10.mp4", "clip2.mp4"),
            select().slides.map { it.item.name })
    }

    @Test fun originalDimensionsAndDate() {
        val row = Json.parseToJsonElement("""{"type":"PHOTO","createTime":"2025-04-01T12:30:00Z",
            "mediaFile":{"filename":"original.jpg","baseUrl":"https://lh3.googleusercontent.com/example",
            "mediaFileMetadata":{"width":6000,"height":"4000","cameraModel":"Test camera"}}}""")
        val item = checkNotNull(pickedFile(row.jsonObject, mutableSetOf()))
        val photo = PickerSelection(listOf(item), "cloud", PhotoOrder.TAKEN, SmbOrder.NAME).photos.single()
        val meta = checkNotNull(photo.original)
        assertEquals(6000, meta.width)
        assertEquals(4000, meta.height)
        assertEquals("Test camera", meta.camera)
        assertNotNull(meta.taken)
        assertEquals("0", photo.ref.path)
    }

    @Test fun photoOrderAndIndicesStayAligned() {
        val selection = select()
        assertEquals(listOf("3","1","5"), selection.photos.map { it.ref.path })
        for (order in listOf(PhotoOrder.TAKEN, PhotoOrder.MODIFIED)) {
            val dated = select(order)
            assertEquals(listOf(1,3,5), dated.rows.take(3))
            assertEquals(dated.rows.take(3), dated.photos.map { it.ref.path.toInt() })
            assertNull(dated.photos.last().original?.taken)
        }
    }

    @Test fun siblingsAndPlaybackSkipUnprocessedItems() {
        val selection = select()
        assertEquals(listOf("4","0"), selection.playable)
        assertEquals(listOf("0","4"), select(videos = SmbOrder.DATE).playable)
        assertNull(selection.progress["2"])
        assertEquals("0", selection.progress["4"]?.next)
        assertEquals("4", selection.progress["0"]?.previous)
        val queue = VideoQueue("picker", selection.playable, false, true)
        assertTrue(queue.advance(0,1))
        assertEquals("0", queue.current)
        assertTrue(queue.advance(1,1))
        assertEquals("4", queue.current)
    }

    @Test fun progressBelongsToOneSelection() {
        val first = select().progress.getValue("4")
        first.save(7_500)
        assertEquals(7_500L, first.positionMs)
        assertEquals(0L, select().progress.getValue("4").positionMs)
        first.finish()
        assertTrue(first.watched)
        assertEquals(0L, first.positionMs)
        first.restart()
        assertFalse(first.watched)
    }
}
