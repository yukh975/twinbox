package net.yukh.twinbox

import net.yukh.twinbox.net.*
import net.yukh.twinbox.smb.SmbItem
import org.junit.Assert.*
import org.junit.Test

class LegacyMediaTest {
    @Test fun containers() {
        for (ext in listOf("AVI", "mpg", "MPEG", "wmv", "RM", "rMvB", "ram", "asf", "wma", "ra")) {
            val name = "Movie.$ext"
            assertTrue(SmbItem(name, name, false).isPlayable)
            assertFalse(SmbItem(name, name, true).isPlayable)
            assertEquals(ext.lowercase(), legacyFormat(name, null))
            assertEquals(ext.lowercase(), legacyFormat(null, NetworkMedia("https://example.org/$name?q=.mp4", name)))
        }
        assertNull(legacyFormat("file.mkv", null))
        assertNull(legacyFormat(null, NetworkMedia("rtsp://example.org/test.avi", "camera")))
        assertNull(legacyFormat(null, NetworkMedia("https://example.org/a.m3u8", "playlist")))
        assertEquals("wmv", legacyFormat(null, NetworkMedia("http://example.org/stream", "", "video/x-ms-wmv")))
    }

    @Test fun realMediaAndReferences() {
        assertNull(readRam(".RMF1234".byteInputStream()))
        assertNull(readRam(byteArrayOf(46, 114, 97, -3).inputStream()))
        assertEquals("data.rm", readRam("\uFEFF# comment\r\n data.rm\r\n--stop--".byteInputStream()))
        val url = "https://example.org/show/link.ram"
        assertEquals("https://example.org/show/movie.rm", ramTarget("movie.rm", null, url) { error(it) })
        assertEquals("ep/part 1.rm", ramTarget("../ep/part 1.rm", "playlist/link.ram", url) { it })
        assertEquals("rtsp://example.org/a", ramTarget("rtsp://example.org/a", "a.ram", url) { error(it) })
    }

    @Test fun rejectUnsafeOrEmptyPointers() {
        for (entry in listOf("../clip.rm", "smb://outside/share/file", "file:///abc", "//host/file", "loop.ram", "C:\\movie.rm")) {
            assertTrue(entry, runCatching { ramTarget(entry, "file.ram", "http://localhost/") { it } }.isFailure)
        }
        for (data in listOf("", "# blank", "\u0000", "a".repeat(16_385))) {
            assertTrue(runCatching { readRam(data.byteInputStream()) }.isFailure)
        }
    }
}
