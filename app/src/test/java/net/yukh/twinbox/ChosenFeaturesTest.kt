package net.yukh.twinbox

import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.player.jumpTarget
import net.yukh.twinbox.ui.smb.*
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

class ChosenFeaturesTest {
    @Test fun seekBounds() {
        fun parse(vararg digits: String) = jumpTarget(digits.toList(), 4_000_000L)
        assertEquals(3_723_000L, parse("1","02","03"))
        assertEquals(42_000L, parse("","","42"))
        assertEquals(0L, parse("0","",""))
        assertNull(parse("","",""))
        assertNull(parse("1","06","40"))
        assertNull(parse("0","60","00"))
        assertNull(parse("0","05","60"))
        assertNull(parse("-1","01","01"))
    }
    @Test fun searchStaysBelowRoot() = runBlocking {
        val seen = mutableListOf<String>()
        val hits = searchFolder("shows", " СЕЗОН ", { dir ->
            seen += dir
            when (dir) {
                "shows" -> listOf(SmbItem("Сезон", "shows/Сезон", true),
                    SmbItem("closed","shows/closed",true), SmbItem("..","shows/..",true),
                    SmbItem("other", "other", true))
                "shows/Сезон" -> listOf(SmbItem("сезон.mkv", "shows/Сезон/сезон.mkv", false))
                else -> throw IOException()
            }
        }) {}
        assertEquals(2, hits.hits.size)
        assertEquals(1, hits.skipped)
        assertEquals(3, seen.size)
        assertTrue(hits.complete)
    }
    @Test fun searchStopsAtLimitAndPropagatesCancellation() = runBlocking {
        val files = List(230) { SmbItem("item$it", "item$it", false) }
        val page = searchFolder("", "item", {files}) {}
        assertEquals(200, page.hits.size)
        assertTrue(page.limited)
        try { searchFolder("", "item", {throw CancellationException()}) {}; fail() }
        catch (_: CancellationException) { }
    }
    @Test fun speedTestDoesNotDownloadWholeFile() = runBlocking {
        var closed = false
        val bytes = sampleRead {
            object: InputStream() {
                override fun read() = error("expected block read")
                override fun read(buf: ByteArray, off: Int, len: Int) = len
                override fun close() { closed = true }
            }
        }
        assertEquals(16L * 1024 * 1024, bytes.bytes)
        assertTrue(closed)
        assertEquals(8.0, SpeedSample(1_000_000,1_000_000_000).mbps, 0.0001)
    }
    @Test fun mixedShowDefaultsAndBackup() {
        val old = Json.decodeFromString<PhotoSettings>("{}")
        assertFalse(old.includeClips || old.clipSound)
        val enabled = old.copy(includeClips = true, clipSound = true)
        assertEquals(enabled,Json.decodeFromString<PhotoSettings>(Json.encodeToString(PhotoSettings.serializer(),enabled)))
    }
    @Test fun remindersExpireAndDoNotCollide() {
        val r = Reminder("TV", "Title", 50, 100)
        assertFalse(r.active(49))
        assertTrue(r.active(50))
        assertFalse(r.active(100))
        assertNotEquals(r.key, r.copy(channel="Other").key)
        assertNotEquals(r.key, r.copy(start=60).key)
        assertTrue(r.copy(end=2_000_000).active(1_000_000))
    }
    @Test fun reminderResolvesVisibleChannelAfterPlaylistReorder() {
        val original = TvChannel("old","TV","","Sports",playlistId = "one")
        val other = original.copy(playlistId = "two")
        val r = Reminder(original, Program(10, 20, "Show"))
        val moved = original.copy(id = "new")
        assertEquals(moved, r.resolve(listOf(other, moved)))
        assertNull(r.resolve(listOf(other)))
        val legacy = Reminder("TV","Show",10,20)
        assertEquals(moved, legacy.resolve(listOf(moved)))
        assertNull(legacy.resolve(listOf(other, moved)))
        assertNull(legacy.resolve(listOf(moved.copy(group="18+"))))
    }
    @Test fun pinPersistsButUnlockDoesNot() = runBlocking {
        val dir = Files.createTempDirectory("local-pin").toFile()
        try {
            val file = dir.resolve("iptv")
            val pin = ParentalPin(file)
            assertEquals(PinResult.OK,pin.submit(PinAction.SET,"0123"))
            assertEquals(PinMode.LOCKED,pin.mode.value)
            assertEquals(PinResult.WRONG,pin.submit(PinAction.UNLOCK,"1234"))
            assertEquals(PinResult.OK,pin.submit(PinAction.UNLOCK,"0123"))
            assertEquals(PinMode.OPEN,pin.mode.value)
            assertEquals(PinMode.LOCKED,ParentalPin(file).mode.value)
            pin.lock()
            assertEquals(PinMode.LOCKED,pin.mode.value)
            assertEquals(PinResult.WRONG,pin.submit(PinAction.REMOVE,"9999"))
            assertEquals(PinResult.OK,pin.submit(PinAction.REMOVE,"0123"))
            assertEquals(PinMode.OFF,pin.mode.value)
            assertFalse(file.exists())
        } finally { dir.deleteRecursively() }
    }
}
