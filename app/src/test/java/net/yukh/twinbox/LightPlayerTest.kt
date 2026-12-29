package net.yukh.twinbox

import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.smb.ReconnectingStream
import net.yukh.twinbox.smb.readFolder
import net.yukh.twinbox.ui.iptv.FAVORITE_CHANNELS
import net.yukh.twinbox.ui.iptv.channelsInGroup
import net.yukh.twinbox.ui.player.TrackChoice
import net.yukh.twinbox.ui.player.matchAudio
import net.yukh.twinbox.ui.player.numberedChannel
import net.yukh.twinbox.ui.photos.PhotoLaunch
import net.yukh.twinbox.ui.photos.PhotoRequest
import net.yukh.twinbox.ui.photos.frameRequest
import org.junit.Assert.*
import org.junit.Test

class LightPlayerTest {
    @Test fun frameShortcutUsesChosenFolderIndependentlyOfAutomaticStartup() {
        val share = Share("id", "Pictures", "nas.invalid", "photos")
        val state = AppState(shares = listOf(share))
        assertNull(state.frameRequest())
        val folder = PhotoRef(share.id, "TV")
        val ready = state.copy(photos = PhotoSettings(frame = folder, recursive = true))
        val expected = PhotoRequest(folder, show = true, recursive = true, launch = PhotoLaunch.FRAME)
        assertEquals(expected, ready.frameRequest())
        assertNull(ready.frameRequest(automatic = true))
        val auto = ready.copy(photos = ready.photos.copy(autoFrame = true))
        assertEquals(expected, auto.frameRequest())
        assertEquals(expected.copy(launch = PhotoLaunch.AUTO_FRAME), auto.frameRequest(automatic = true))
        assertNull(auto.copy(shares = emptyList()).frameRequest())
        assertNull(auto.copy(shares = emptyList()).frameRequest(automatic = true))
        val oldOrder = defaultCards.filterNot { it == "frame" }
        assertEquals(oldOrder + "frame", defaultCards.orderedCards(oldOrder) { it })
        assertEquals("frame", oldOrder.moveCard("frame", -1)[oldOrder.lastIndex])
    }

    @Test fun navigationSoundPreferenceSurvivesBackupAndSectionReset() {
        val json = kotlinx.serialization.json.Json
        val legacy = json.decodeFromString(AppState.serializer(), "{}")
        assertTrue(legacy.navigationSounds)
        val muted = legacy.copy(navigationSounds = false)
        val restored = json.decodeFromString(AppState.serializer(), json.encodeToString(AppState.serializer(), muted))
        assertFalse(restored.navigationSounds)
        assertFalse(restored.defaultsFor(SettingsGroup.SECTIONS).navigationSounds)
        assertTrue(restored.defaultsFor(SettingsGroup.HOME).navigationSounds)
    }

    @Test fun shelfOrderIsIndependentAndSurvivesBackupAndVisibilityChanges() {
        val state = AppState(homeOrder = defaultCards.reversed(), showClock = false,
            hiddenSections = setOf(HomeSection.FAVORITES)).moveShelf(HomeSection.CONTINUE, 1)
        val json = kotlinx.serialization.json.Json
        val restored = json.decodeFromString(AppState.serializer(), json.encodeToString(AppState.serializer(), state))
        assertEquals(defaultCards.reversed(), restored.homeOrder)
        assertFalse(restored.showClock)
        assertEquals(listOf(HomeSection.FOLDERS, HomeSection.CONTINUE, HomeSection.FAVORITES, HomeSection.RECENT),
            restored.copy(hiddenSections = emptySet()).orderedShelves())
        assertEquals(restored, restored.moveShelf(HomeSection.FOLDERS, -1))
        assertEquals(defaultShelves, restored.defaultsFor(SettingsGroup.SECTIONS).orderedShelves())
        assertTrue(restored.defaultsFor(SettingsGroup.HOME).showClock)
        val old = json.decodeFromString(AppState.serializer(), "{}")
        assertTrue(old.showClock)
        assertEquals(defaultShelves, old.orderedShelves())
    }

    @Test fun cardOrderSurvivesHiddenAndFutureSections() {
        val order = emptyList<String>().moveCard("guide", -1)
        assertEquals(listOf("guide", "tv"), order.take(2))
        assertEquals(order, order.moveCard("guide", -1))
        assertEquals(listOf("guide", "link", "new"),
            listOf("link", "new", "guide").orderedCards(order) { it })
        assertEquals(defaultCards, order.moveCard("tv", -1))
    }

    @Test fun seriesUsesTrackNameAndLanguageNotPerFileIds() {
        fun track(name: String, lang: String) = TrackChoice(name, lang, 1, null, 4, name, lang)
        val audio = listOf(track("Original", "en"), track("Alternate", "ru"), track("Studio", "ru"))
        val saved = SeriesAudio("share|series", "Studio", "ru", 1)
        assertEquals(2, saved.matchAudio(audio))
        assertEquals(0, saved.matchAudio(audio.reversed()))
        assertEquals(-1, saved.matchAudio(audio.take(1)))
        assertEquals(-1, saved.matchAudio(emptyList()))
    }

    @Test fun retryStartsAtNextUnreadByteEvenAfterSeek() {
        val data = "0123456789".toByteArray()
        val offsets = mutableListOf<Long>()
        val waits = mutableListOf<Long>()
        val stream = ReconnectingStream(2, { waits.add(it) }) { offset ->
            offsets.add(offset)
            if (offset != 2L) data.inputStream(offset.toInt(), data.size - offset.toInt())
            else object : InputStream() {
                var pos = 2
                override fun read() = if (pos == 5) throw IOException("offline") else data[pos++].toInt()
                override fun read(b: ByteArray, off: Int, len: Int): Int {
                    if (pos == 5) throw IOException("offline")
                    return super.read(b, off, len)
                }
            }
        }
        assertEquals("23456789", stream.use { it.readBytes().decodeToString() })
        assertEquals(listOf(2L, 5L), offsets)
        assertEquals(listOf(500L), waits)
        assertTrue(runCatching { stream.read() }.exceptionOrNull() is InterruptedIOException)
    }

    @Test fun recoverOnlyTransientReadFailures() {
        for (error in listOf(FileNotFoundException(), InterruptedIOException(), IOException())) {
            var calls = 0
            val stream = ReconnectingStream(0, {}) { calls++; throw error }
            assertSame(error, runCatching { stream.read() }.exceptionOrNull())
            assertEquals(if (error.javaClass == IOException::class.java) 3 else 1, calls)
        }
        var calls = 0
        runCatching { runBlocking { readFolder(true) { calls++; throw FileNotFoundException() } } }
        assertEquals(1, calls)
    }

    @Test fun photoStarsDoNotModifyOtherAlbums() {
        val ref = PhotoRef("s", "one.jpg")
        val initial = AppState(photoAlbums = listOf(PhotoAlbum("a", "Trip", listOf(ref))))
        val added = initial.toggleStar(ref)
        assertTrue(added.favoritePhoto(ref))
        assertEquals(initial, added.toggleStar(ref))
    }

    @Test fun digitsFollowDisplayedNumbersAndSkipRestrictedChannels() {
        val a = TvChannel("a", "A", "test", number = 71)
        val b = TvChannel("b", "B", "test")
        val adult = TvChannel("c", "C", "test", "Adult", number = 4)
        val all = listOf(a, b, adult)
        assertEquals(listOf(b, a), channelsInGroup(all, FAVORITE_CHANNELS, listOf("B", "A", "C"), emptyList()))
        assertEquals(a, numberedChannel(all, "071"))
        val conflict = listOf(a.copy(number = 2), b, a.copy(id = "third", number = 2))
        assertArrayEquals(intArrayOf(2, 3, 4), net.yukh.twinbox.ui.iptv.remoteNumbers(conflict))
        assertEquals(b, numberedChannel(conflict, "3"))
        assertEquals(b, numberedChannel(all, "2"))
        listOf("", "0", "4", "99", "-1").forEach { assertNull(numberedChannel(all, it)) }
    }

    @Test fun undoDoesNotRollBackSettingsOrNewPlayback() {
        val initial = AppState(resume = mapOf("share|x" to 40L), watched = setOf("share|y"),
            resumeCard = ResumeCard("share|x", 5))
        val undo = initial.undoHistory(StorageItem.FILE_HISTORY)
        val cleared = initial.clearHistory(StorageItem.FILE_HISTORY).copy(reduceMotion = true)
        assertEquals(initial.copy(reduceMotion = true), undo.restore(cleared))
        val newer = cleared.copy(resume = mapOf("share|z" to 10L))
        assertEquals(newer, undo.restore(newer))
    }

    @Test fun onlyLastUndoIsAvailableAndOnlyOnce() = runBlocking {
        val first = RemovedItem { it }
        val last = RemovedItem { it }
        val window = RemovalWindow(this)
        window.offer(first)
        window.offer(last)
        assertFalse(window.consume(first))
        assertTrue(window.consume(last))
        assertFalse(window.consume(last))
        assertNull(window.pending.value)
    }

    @Test fun cleanupHonorsAgeSizeAndDisabledCache() {
        val root = Files.createTempDirectory("thumbs").toFile()
        try {
            val dir = root.resolve("photo-thumbnails").apply { mkdir() }
            val now = System.currentTimeMillis()
            fun add(name: String, age: Long) = dir.resolve(name).apply {
                writeBytes(ByteArray(600_000))
                setLastModified(now - age)
            }
            val expired = add("expired.jpg", CACHE_LIFETIME_MS + 5_000)
            val incomplete = add("frame.tmp", 0)
            val old = add("old.jpg", 8_000)
            val current = add("new.jpg", 1_000)
            val store = PhotoStore(root)
            store.trim(2, now)
            assertFalse(expired.exists() || incomplete.exists())
            assertEquals(1_200_000L, store.bytes)
            store.trim(1, now)
            assertFalse(old.exists())
            assertTrue(current.exists())
            store.trim(0, now)
            assertEquals(0L, store.bytes)
        } finally {
            root.deleteRecursively()
        }
    }
}
