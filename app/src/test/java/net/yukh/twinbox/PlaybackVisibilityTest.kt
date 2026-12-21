package net.yukh.twinbox

import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.ui.player.keepPlayerInfoVisible
import org.junit.Assert.*
import org.junit.Test

class PlaybackVisibilityTest {
    @Test fun hidingGroupsIsReversibleWithoutReloadingThePlaylist() {
        val groups = listOf("News", "18+", "Для взрослых", "Adult", "Sport")
        val channels = groups.mapIndexed { i, group -> TvChannel("$i", "Channel $i", "", group) }
        assertEquals(listOf("News", "Sport"), M3u.sortedGroups(channels.visibleChannels(true)))
        assertEquals(groups, M3u.sortedGroups(channels.visibleChannels(false)))
        assertNull(channels.lastPlayable("Channel 2", "2"))
    }

    @Test fun savedDiagnosticsDoNotPinNewSmbFiles() {
        assertFalse(keepPlayerInfoVisible(enabled = true, smb = true, pinned = false))
        assertTrue(keepPlayerInfoVisible(enabled = true, smb = true, pinned = true))
        assertFalse(keepPlayerInfoVisible(enabled = false, smb = true, pinned = true))
        assertTrue(keepPlayerInfoVisible(enabled = true, smb = false, pinned = false))
        assertFalse(keepPlayerInfoVisible(enabled = false, smb = false, pinned = false))
    }
}
