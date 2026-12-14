package net.yukh.twinbox

import kotlinx.serialization.json.Json
import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.smb.orderedBy
import org.junit.Assert.*
import org.junit.Test

class PlaybackPreferencesTest {
    @Test fun previousChannelSkipsAdultMissingAndCurrent() {
        val a = TvChannel("1", "News", "")
        val b = TvChannel("2", "Film", "")
        val hidden = TvChannel("3", "Other", "", "Adult")
        val channels = listOf(a, hidden, b)
        assertEquals(b, channels.previousPlayable(a, listOf("News", "Other", "Deleted", "Film")))
        assertEquals(a, channels.previousPlayable(b, listOf("Film", "News")))
        assertNull(channels.previousPlayable(hidden, listOf("News")))
        assertNull(channels.lastPlayable("Other", "3"))
        assertNull(channels.lastPlayable("Deleted", "1"))
        assertEquals(b, channels.lastPlayable("Film", "1"))
        assertNull((channels + b.copy(id = "4")).lastPlayable("Film", "1"))
    }

    @Test fun sortKeepsFoldersFirstAndPreservesNaturalOrderForTies() {
        val folder = SmbItem("A", "A", true)
        val a = SmbItem("2", "2", false, 90, 1)
        val b = SmbItem("10", "10", false, 30, 2)
        val c = SmbItem("20", "20", false, 90, 3)
        val files = listOf(folder, a, b, c)
        assertEquals(listOf(folder, a, c, b), files.orderedBy(SmbOrder.SIZE))
        assertEquals(listOf(folder, c, b, a), files.orderedBy(SmbOrder.DATE))
        assertEquals(listOf(folder, a, b, c), files.orderedBy(SmbOrder.NAME))
    }

    @Test fun cachesClearIndependentlyAndReopen() = kotlinx.coroutines.runBlocking {
        val root = androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext.cacheDir
        val dir = java.nio.file.Files.createTempDirectory(root.toPath(), "cache-test").toFile()
        val media = net.yukh.twinbox.smb.SmbMediaCache(dir)
        val guide = EpgCache(dir)
        try {
            val share = Share("s", "S", "test")
            val file = SmbItem("name", "path", false)
            val info = net.yukh.twinbox.smb.SmbMediaInfo(1000L, 1920, 1080)
            media.save(share, file, info)
            val now = System.currentTimeMillis()
            guide.save("test", Epg(mapOf("a" to listOf(Program(now, now + 60000, "News")))))
            assertTrue(guide.bytes > 0 && media.bytes > 0)
            media.clear()
            assertEquals(0L, media.bytes)
            assertNotNull(guide.read("test"))
            assertTrue(media.cached(share, listOf(file)).isEmpty())
            media.save(share, file, info)
            guide.clear()
            assertNull(guide.read("test"))
            assertEquals(info, media.cached(share, listOf(file))[file])
        } finally {
            media.clear()
            dir.deleteRecursively()
        }
    }

    @Test fun clearHistoryIsSelective() {
        val original = AppState(recentChannels = listOf("News"), lastChannelKey = "N",
            favoriteChannels = listOf("News"), favorites = listOf("A"), watched = setOf("A|file"),
            resume = mapOf("B|file" to 123L), lastPath = "A")
        assertEquals(original.copy(lastChannelKey = null, recentChannels = emptyList()),
            original.clearHistory(StorageItem.CHANNEL_HISTORY))
        assertEquals(original.copy(resume = emptyMap(), watched = emptySet()),
            original.clearHistory(StorageItem.FILE_HISTORY))
    }

    @Test fun intervalsAreIndependent() {
        val hour = 3600_000L
        val now = 100 * hour
        val state = AppState(playlists = listOf(Playlist("a", "A", "https://example.org", loadedAt = now - hour)),
            playlistHours = 12, guideHours = 3)
        assertEquals(2 * hour, state.nextRefreshDelay(now - hour, now))
        assertEquals(hour, state.copy(guideHours = 12).nextRefreshDelay(now - 11 * hour, now))
        assertEquals(11 * hour, state.nextRefreshDelay(0L, now))
        assertNull(AppState().nextRefreshDelay(now, now))
    }

    @Test fun shiftedGuideDoesNotMutateSource() {
        val p = Program(0L, 60000L, "A")
        val raw = Epg(mapOf("ch" to listOf(p)))
        val keys = listOf("CH")
        for (minutes in listOf(-180, 0, 30, 180)) {
            val guide = raw.shifted(minutes)
            val delta = minutes * 60000L
            assertEquals(delta, guide.now(keys, delta)?.start)
            assertEquals(delta + p.stop, guide.lineup(keys, delta).single().stop)
            assertNull(guide.now(keys, delta + p.stop))
            assertEquals(p, raw.now(keys, 0L))
        }
    }

    @Test fun startupRespectsHiddenSections() {
        val state = AppState(startSection = HomeSection.SMB)
        assertEquals(HomeSection.SMB, state.visibleStart())
        assertNull(state.copy(hiddenSections = setOf(HomeSection.SMB)).visibleStart())
        assertNull(state.copy(startSection = HomeSection.CONTINUE).visibleStart())
        assertNull(AppState().visibleStart())
    }

    @Test fun oldSettingsAndEncryptedRoundTrip() {
        val old = Json.decodeFromString<AppState>("""{"recentChannels":["News"],"bufferSec":10}""")
        assertFalse(old.autoPlayLast || old.showStreamInfo)
        assertTrue(old.hiddenSections.isEmpty())
        assertEquals(10, old.iptvBufferSeconds())
        val configured = old.copy(autoPlayLast = true, showStreamInfo = true, smbOrder = SmbOrder.DATE,
            preferredAudio = "zh", confirmExit = true, startSection = HomeSection.GUIDE,
            playlistHours = 24, guideHours = 3, guideOffsetMinutes = -90, reconnectAttempts = 2,
            fileBehavior = FileBehavior.RESUME, osdSeconds = 15, subtitlePercent = 150,
            subtitleColor = SubtitleColor.YELLOW, hiddenSections = setOf(HomeSection.SMB, HomeSection.LINK))
        val code = "1234567890123456".toCharArray()
        assertEquals(configured, SettingsBackup.decode(SettingsBackup.encode(configured, code), code).state)
    }
}
