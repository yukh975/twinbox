package net.yukh.twinbox

import androidx.test.ext.junit.runners.AndroidJUnit4
import net.yukh.twinbox.data.AppState
import net.yukh.twinbox.data.Playlist
import net.yukh.twinbox.data.Server
import net.yukh.twinbox.data.SettingsBackup
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsBackupTest {
    private val code = "0011223344556677".toCharArray()
    private val state = AppState(
        playlists = listOf(Playlist("abc", "TV", "https://example.org/list", 20, 123, "old error")),
        servers = listOf(Server("s", "nas", user = "example", password = "test-secret")),
        favoriteChannels = listOf("Канал"),
        resume = mapOf("s|movie.mkv" to 125000L),
        watched = setOf("s|previous.mkv"),
        iptvBufferSec = 15,
        watchedBeforeEndSec = 180,
    )

    @Test fun preservesSettingsWithoutStalePlaylistData() {
        val bytes = SettingsBackup.encode(state, code)
        assertFalse(bytes.decodeToString().contains("test-secret"))
        assertFalse(bytes.contentEquals(SettingsBackup.encode(state, code)))
        val expected = state.copy(playlists = listOf(Playlist("abc", "TV", "https://example.org/list")))
        assertEquals(expected, SettingsBackup.decode(bytes, code).state)
    }

    @Test fun rejectsWrongKeyAndDamagedFiles() {
        val bytes = SettingsBackup.encode(state, code)
        assertTrue(runCatching { SettingsBackup.decode(bytes, "0123456789123456".toCharArray()) }.isFailure)
        assertTrue(runCatching { SettingsBackup.decode(bytes.copyOf(16), code) }.isFailure)
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 1).toByte()
        assertTrue(runCatching { SettingsBackup.decode(bytes, code) }.isFailure)
    }
}
