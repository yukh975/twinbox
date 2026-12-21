package net.yukh.twinbox

import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.ui.player.PlayerOverlay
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

    @Test fun startupUsesConfiguredTimeoutEvenWithIncidentalFocus() {
        for (seconds in net.yukh.twinbox.data.OSD_SECONDS) {
            assertEquals(seconds * 1_000L, PlayerOverlay.STARTUP.timeoutMillis(seconds, false, true))
            assertEquals(seconds * 1_000L, PlayerOverlay.STARTUP.timeoutMillis(seconds, true, true))
        }
    }

    @Test fun manualControlsStayOnlyWhileNavigatingButtons() {
        val menu = PlayerOverlay.MANUAL
        assertEquals(6_000L, menu.timeoutMillis(6, false, true))
        assertNull(menu.timeoutMillis(6, true, true))
        assertEquals(12_000L, menu.timeoutMillis(12, false, true))
        assertEquals(3_000L, PlayerOverlay.SEEK.timeoutMillis(3, false, true))
    }

    @Test fun dialogsSuspendTimeoutAndExplicitPhonePinSurvives() {
        for (mode in PlayerOverlay.entries) assertNull(mode.timeoutMillis(6, false, false))
        assertNull(PlayerOverlay.PINNED_INFO.timeoutMillis(6, false, true))
        assertNull(PlayerOverlay.HIDDEN.timeoutMillis(6, false, true))
    }
}
