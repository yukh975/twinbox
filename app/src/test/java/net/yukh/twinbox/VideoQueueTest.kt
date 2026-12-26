package net.yukh.twinbox

import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.SmbOrder
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.player.VideoQueue
import net.yukh.twinbox.ui.player.folderVideos
import org.junit.Assert.*
import org.junit.Test

class VideoQueueTest {
    @Test fun traversalRespectsScopeAndSkipsNonVideo() = runBlocking {
        val share = Share("a", "Movies", "fixture.invalid")
        suspend fun list(s: Share, path: String): List<SmbItem> {
            assertEquals(share, s)
            return buildList {
                add(SmbItem("video.MP4", "$path/video.MP4", false))
                add(SmbItem("photo.jpg", "$path/photo.jpg", false))
                add(SmbItem("song.mp3", "$path/song.mp3", false))
                if (path.length < 201) add(SmbItem("a", "$path/a", true))
            }
        }
        assertEquals(listOf("a/video.MP4"), folderVideos(share, "a", false, SmbOrder.NAME, ::list))
        val all = folderVideos(share, "a", true, SmbOrder.NAME, ::list)
        assertEquals((0..100).map { "a" + "/a".repeat(it) + "/video.MP4" }, all)
    }

    @Test fun togglingWhilePlayingDoesNotConsumeOrRepeatItems() {
        val paths = (0..23).map { "$it.mp4" }
        val q = VideoQueue("id", paths, false, false)
        val seen = mutableSetOf<String>()
        repeat(paths.size) { i ->
            val playing = q.current
            assertTrue(seen.add(playing))
            q.change(i % 2 == 0, i % 3 == 0)
            assertEquals(playing, q.current)
            assertEquals(i, q.generation)
            val next = q.peek(1)
            if (i < paths.lastIndex) {
                if (!q.shuffle) assertEquals(paths.first { it !in seen }, next)
                assertTrue(q.advance(i, 1))
                assertTrue(q.advance(i, 1))
                assertEquals(next, q.current)
            }
        }
        assertEquals(paths.toSet(), seen)
        assertFalse(q.advance(q.generation, 1))
    }

    @Test fun loopAndPreviousRespectQueueBoundary() {
        val q = VideoQueue("id", listOf("a", "b"), false, false)
        assertNull(q.peek(-1))
        assertTrue(q.advance(0, 1))
        assertNull(q.peek(1))
        q.change(true, true)
        assertEquals("a", q.peek(1))
        assertTrue(q.advance(1, 1))
        assertEquals("b", q.peek(-1))
        val one = VideoQueue("id", listOf("a"), true, true)
        assertTrue(one.advance(0, 1))
        assertEquals(1, one.generation)
        one.change(true, false)
        assertFalse(one.advance(1, 1))
    }
}
