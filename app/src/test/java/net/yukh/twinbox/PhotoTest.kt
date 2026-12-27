package net.yukh.twinbox

import kotlinx.serialization.json.Json
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.photos.SlideDeck
import org.junit.Assert.*
import org.junit.Test
import kotlin.random.Random

class PhotoTest {
    @Test fun sortDevicePickerWithoutOpeningCloudFiles() = kotlinx.coroutines.runBlocking {
        val old = Json.decodeFromString<LocalPick>("""{"uri":"content://media/a","name":"a.jpg","size":0}""")
        assertEquals(0L, old.takenMs)
        val picks = listOf(old.copy(takenMs = 1600000000000L),
            old.copy(name = "b.jpg", uri = "content://media/b", takenMs = 1500000000000L))
        val share = Share("test", "gallery", "", kind = ShareKind.GALLERY, picks = picks)
        val state = AppState(shares = listOf(share), photos = PhotoSettings(order = PhotoOrder.TAKEN))
        val store = PhotoStore(java.io.File("."), { _, _ ->
            picks.map { SmbItem(it.name, it.name, false) }
        }) { throw AssertionError("opened a cloud item to sort it") }
        val sorted = store.collect(state, PhotoRef("test", ""), null, false)
        assertEquals(listOf("b.jpg", "a.jpg"), sorted.map { it.item.path })
        assertTrue(sorted.all { it.original?.taken != null })
    }

    @Test fun photosAreNotMovieQueueItems() {
        for (ext in listOf("JPG","jpeg","png","bmp","WebP","heic","HEIF","avif","gif")) {
            val item = SmbItem("a.$ext", "dir/a.$ext", false)
            assertTrue(item.isPhoto)
            assertFalse(item.isPlayable)
            assertFalse(item.copy(isDir = true).isPhoto)
        }
    }

    @Test fun oldAndNewBackups() {
        val old = Json.decodeFromString<SettingsSnapshot>("""{"version":1,"createdAt":1,"state":{"shares":[]}}""")
        assertEquals(PhotoSettings(), old.state.photos)
        val ref = PhotoRef("a","dir")
        val p = PhotoSettings(frame = ref, music = ref, autoFrame = true, pauseIcon = false,
            corner = PhotoCorner.BOTTOM_LEFT, shuffle = true, scale = VideoViewMode.STRETCH)
        val s = AppState(photos = p, shares = listOf(Share("a","a","example.test")),
            photoAlbums = listOf(PhotoAlbum("one","test",listOf(ref.copy(path = "dir/a.jpg")))))
        val bytes = SettingsBackup.encode(s,"example".toCharArray())
        assertEquals(s,SettingsBackup.decode(bytes,"example".toCharArray()).state)
    }

    @Test fun resetIsIsolatedAndIdempotent() {
        val original = AppState(bufferSec = 20, preferredAudio = "ru", confirmExit = true,
            photos = PhotoSettings(interval = 30), favorites = listOf("keep"), epgUrl = "test")
        for (group in SettingsGroup.entries) {
            val reset = original.defaultsFor(group)
            assertEquals(reset,reset.defaultsFor(group))
            assertEquals(original.favorites,reset.favorites)
            if (group != SettingsGroup.IPTV) assertEquals(20,reset.iptvBufferSeconds())
            if (group != SettingsGroup.PHOTOS) assertEquals(original.photos,reset.photos)
            if (group != SettingsGroup.PLAYER) assertEquals(20,reset.bufferSec)
            if (group != SettingsGroup.HOME) assertTrue(reset.confirmExit)
            assertEquals(AppState(), AppState().defaultsFor(group))
        }
        assertEquals(5,original.defaultsFor(SettingsGroup.IPTV).iptvBufferSeconds())
    }

    @Test fun randomCyclesAndLookahead() {
        val items = (1..12).toList()
        val d = SlideDeck(items, 7, true, true, Random(17))
        assertEquals(7, d.current)
        repeat(15) {
            val seen = mutableSetOf<Int>()
            repeat(items.size) {
                val current = d.current!!
                assertTrue(seen.add(current))
                val next = d.next()
                assertNotEquals(current, next)
                assertEquals(next, d.next(commit = true))
            }
        }
    }

    @Test fun switchingOrderKeepsSlideAndSkipsKnownFailures() {
        val initial = SlideDeck((1..8).toList(), 3, false, false, Random(5))
        initial.reject(4)
        assertEquals(5, initial.next())
        val shuffled = initial.reordered(true)
        assertEquals(3, shuffled.current)
        val order = generateSequence { shuffled.next(commit = true) }.toList()
        assertEquals(6, order.size)
        assertEquals(setOf(1, 2, 5, 6, 7, 8), order.toSet())
        val sorted = shuffled.reordered(false)
        assertEquals(order.last(), sorted.current)
        assertNull(sorted.next())
    }

    @Test fun liveRepeatPreservesHistoryAndPendingFrame() {
        val d = SlideDeck((1..6).toList(), 1, false, false, Random(17))
        assertEquals(2, d.next(commit = true))
        val shuffled = d.reordered(true)
        val pending = shuffled.next()
        val looping = shuffled.reordered(true, repeatAll = true)
        assertEquals(pending, looping.next(commit = true))
        val sorted = looping.reordered(false, repeatAll = false)
        assertEquals((3..6).filterNot { it == pending }, generateSequence { sorted.next(commit = true) }.toList())
        assertEquals(1, sorted.reordered(false, repeatAll = true).next(commit = true))
    }

    @Test fun skipBrokenAndStop() {
        val d = SlideDeck(listOf(1,2,3),1,false,false)
        d.reject(2)
        assertEquals(3,d.next(commit = true))
        assertNull(d.next())
        assertEquals(1,d.next(-1,true))
        d.reject(1)
        d.reject(3)
        assertNull(d.next())
    }
}
