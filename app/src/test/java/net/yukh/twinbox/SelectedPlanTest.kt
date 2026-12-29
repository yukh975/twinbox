package net.yukh.twinbox

import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.net.RemoteFolder
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.home.continueVideos
import net.yukh.twinbox.ui.player.*
import org.junit.Assert.*
import org.junit.Test

class SelectedPlanTest {
    private val source = Share("s", "Test", "host")
    private val recent = AppState(
        shares = listOf(source),
        resumeCard = ResumeCard("s|last.mkv", 11L),
        resume = linkedMapOf("s|one.mkv" to 100L, "s|two.mp4" to 200L, "s|track.mp3" to 300L,
            "missing|gone.mkv" to 100L, "s|last.mkv" to 300L)
    )

    @Test fun oneCardByDefaultAndNoResurrectionAfterDismiss() {
        assertEquals(listOf("s|last.mkv"), recent.continueVideos().map { it.first.key })
        assertTrue(recent.copy(resumeCard = null).continueVideos().isEmpty())
        val more = recent.copy(continueCount = 3, dismissedVideos = setOf("s|two.mp4"))
        assertEquals(listOf("s|last.mkv", "s|one.mkv"), more.continueVideos().map { it.first.key })
        assertEquals(200L, more.resume["s|two.mp4"])
    }

    @Test fun historyCanBeClearedAndUndone() {
        val state = recent.copy(viewedAt = mapOf("s|last.mkv" to 123L), dismissedVideos = setOf("s|two.mp4"))
        val empty = state.clearHistory(StorageItem.FILE_HISTORY)
        assertTrue(empty.viewedAt.isEmpty() && empty.dismissedVideos.isEmpty())
        assertEquals(state, state.undoHistory(StorageItem.FILE_HISTORY).restore(empty))
        assertTrue(state.dropSources(setOf("s")).viewedAt.isEmpty())
    }

    @Test fun playlistRefreshDoesNotHideTheWrongChannel() {
        val channel = TvChannel("p-0", "Sports", "https://test.invalid/one", playlistId = "p")
        assertEquals(channel.visibilityKey, channel.copy(id = "p-1", url = "https://test.invalid/two").visibilityKey)
        assertNotEquals(channel.visibilityKey, channel.copy(name = "News").visibilityKey)
    }

    @Test fun archiveIsLimitedToPastProgramsAndKnownTokens() {
        val input = "#EXTM3U\n#EXTINF:-1 catchup-source=\"/vod/{utc}/{duration}?end={utcend}\" " +
            "backup-url=\"https://second.invalid/live\",News\nhttps://first.invalid/live"
        val channel = M3u.parse(input, "p").channels.single()
        val program = Program(5000L, 25000L, "News")
        assertEquals("https://second.invalid/live", channel.backupUrl)
        assertEquals("https://first.invalid/vod/5/20?end=25", channel.archive(program, 30000L))
        assertNull(channel.archive(program, 10000L))
        assertNull(channel.copy(catchupUrl = "file:///test").archive(program, 30000L))
        assertNull(channel.copy(catchupUrl = "/{unknown}").archive(program, 30000L))
    }

    @Test fun playbackOptionsAreIndependent() {
        val input = SkipSteps(0, normalSec = 15, verticalMinutes = 3)
        assertEquals(15000L, input.press(1).target(0))
        assertEquals(180000L, input.press(1, large = true).target(0))
        val queue = VideoQueue("s", listOf("broken", "video"), false, true)
        assertTrue(queue.skipBroken(queue.generation))
        assertEquals("video", queue.current)
        assertFalse(queue.skipBroken(queue.generation))
    }

    @Test fun subtitleFilesPreferTheMatchingTitle() {
        val names = listOf("Other.ass", "film.en.SRT", "poster.jpg", "Film.vtt")
        val items = names.map { SmbItem(it, "dir/$it", false) }
        assertEquals(listOf("dir/film.en.SRT", "dir/Film.vtt", "dir/Other.ass"), subtitleFiles("dir/Film.mp4", items))
    }

    @Test fun remoteUrlCannotStoreCredentialsOrEscapeRoot() {
        for (url in listOf("https://user:secret@test.invalid", "file:///sdcard", "ftp://test.invalid/a/../b",
                "sftp://test.invalid/a?secret=test")) {
            assertTrue(runCatching { RemoteFolder(source.copy(host = url)) }.isFailure)
        }
        val dav = RemoteFolder(source.copy(host = "https://test.invalid/media"))
        assertThrows(IllegalArgumentException::class.java) { dav.stream("../other", 0) }
    }
}
