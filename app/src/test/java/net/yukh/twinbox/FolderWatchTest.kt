package net.yukh.twinbox

import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import org.junit.Assert.*
import org.junit.Test

class FolderWatchTest {
    private val season = "Shows/One"
    private fun file(name: String) = SmbItem(name, "$season/$name", false)
    private val files = listOf(file("1.mkv"), file("2.AVI"), file("poster.jpg"), file("1.srt"), file("info.nfo"))
    private val complete = AppState(watched = setOf("s|$season/1.mkv", "s|$season/2.AVI"))

    @Test fun lastEpisodeCompletesSeasonAndKnownParents() {
        val result = complete.withFolderWatch("s", season, files) { parent ->
            assertEquals("Shows", parent)
            listOf(SmbItem("One", season, true))
        }
        assertEquals(complete.watched + "s|$season" + "s|Shows", result.watched)
        assertSame(result, result.withFolderWatch("s", season, files))
    }

    @Test fun unwatchedSeasonPreventsParentCompletion() {
        val result = complete.withFolderWatch("s", season, files) {
            listOf(SmbItem("One", season, true), SmbItem("Two", "Shows/Two", true))
        }
        assertTrue("s|$season" in result.watched)
        assertFalse("s|Shows" in result.watched)
    }

    @Test fun newEpisodeResetsOnlyThisFolderAndAncestors() {
        val marks = complete.watched + setOf("s|$season", "s|Shows", "s|Shows/OneTwo", "b|Shows")
        val result = AppState(watched = marks).withFolderWatch("s", season, files + file("3.mp4"))
        assertEquals(marks - "s|$season" - "s|Shows", result.watched)
    }

    @Test fun pausedEpisodeOrMissingEpisodeCannotCountAsFinished() {
        val partial = complete.copy(resume = mapOf("s|$season/1.mkv" to 5000L))
        assertSame(partial, partial.withFolderWatch("s", season, files))
        val missing = complete.copy(watched = complete.watched - "s|$season/2.AVI")
        assertSame(missing, missing.withFolderWatch("s", season, files))
    }

    @Test fun noAutomaticCheckForEmptyPhotoOrRootFolders() {
        assertSame(complete, complete.withFolderWatch("s", "", files))
        assertSame(complete, complete.withFolderWatch("s", season, emptyList()))
        assertSame(complete, complete.withFolderWatch("s", season, files.drop(2)))
    }

    @Test fun historyMatchRespectsFolderAndShareBoundaries() {
        val st = complete.copy(watched = complete.watched + setOf("s|Shows2/a/1.mkv",
            "s|Shows/b/deep/1.mkv", "s|Shows/1.mkv", "other|Shows/c/2.mkv"))
        assertEquals(setOf(season), st.foldersWithHistory("s", "Shows"))
        assertEquals(setOf("Shows"), st.foldersWithHistory("s", ""))
        assertTrue(st.foldersWithHistory("ss", "Shows").isEmpty())
    }
}
