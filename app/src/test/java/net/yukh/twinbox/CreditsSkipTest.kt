package net.yukh.twinbox

import net.yukh.twinbox.ui.player.CreditsSkip
import net.yukh.twinbox.ui.player.SkipSteps
import net.yukh.twinbox.data.*
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditsSkipTest {
    private val duration = 1_800_000L

    @Test fun thresholdDefaultsAndPlayerReset() {
        val old = kotlinx.serialization.json.Json.decodeFromString<AppState>("{}")
        assertEquals(60, old.watchedThreshold())
        assertEquals(60, old.copy(watchedBeforeEndSec = 999).watchedThreshold())
        val disabled = old.copy(watchedBeforeEndSec = 0)
        assertEquals(60, disabled.defaultsFor(SettingsGroup.PLAYER).watchedThreshold())
        assertEquals(0, disabled.defaultsFor(SettingsGroup.SMB).watchedThreshold())
    }

    @Test fun everyPresetAppliesOnlyToForwardActions() {
        for (seconds in WATCHED_BEFORE_END) {
            val boundary = duration - seconds * 1000L
            var calls = 0
            val skip = CreditsSkip(seconds) { calls++ }
            skip.onNext(boundary - 1, duration)
            skip.onSeek(boundary, boundary - 1, duration)
            assertEquals(0, calls)
            skip.onNext(boundary, duration)
            CreditsSkip(seconds) { calls++ }.onSeek(boundary, boundary + 1, duration)
            assertEquals(if (seconds == 0) 0 else 2, calls)
        }
    }

    @Test fun bothActionsUseTheInclusiveTenSecondBoundaryBeforeTheAction() {
        for (remaining in listOf(11_000L, 10_001L, 10_000L, 9_000L)) {
            val position = duration - remaining
            val watched = mutableListOf<String>()
            val seek = CreditsSkip(10) { watched.add("seek") }
            val next = CreditsSkip(10) { watched.add("next") }
            seek.onSeek(position, position + 1_000L, duration)
            next.onNext(position, duration)
            val expected = if (remaining <= 10_000L) listOf("seek", "next") else emptyList()
            assertEquals("remaining=$remaining", expected, watched)
        }
    }

    @Test fun reachingTheCreditsRewindingAndStayingInPlaceDoNotCount() {
        val skip = CreditsSkip(10) { error("Unexpected completion") }
        val position = duration - 9_000L
        skip.onSeek(duration - 11_000L, position, duration)
        skip.onSeek(position, position, duration)
        skip.onSeek(position, position - 1_000L, duration)
        assertFalse(skip.completed)
    }

    @Test fun changingStepSizeUsesPlaybackPositionBeforeTheFirstPress() {
        val series = SkipSteps(duration - 11_000L).press(1).press(1, large = true, duration = duration)
        assertEquals(duration, series.target(duration))
        val skip = CreditsSkip(10) { error("Preview position is not the start position") }
        skip.onSeek(series.startPosition, series.target(duration), duration)
        assertFalse(skip.completed)
    }

    @Test fun completionBelongsOnlyToTheCurrentEpisodeAndIsReportedOnce() {
        val watched = mutableListOf<Int>()
        val first = CreditsSkip(10) { watched.add(1) }
        val second = CreditsSkip(10) { watched.add(2) }
        first.onSeek(duration - 9_000L, duration - 5_000L, duration)
        first.onNext(duration - 5_000L, duration)
        assertTrue(first.completed)
        assertFalse(second.completed)
        assertEquals(listOf(1), watched)
    }

    @Test fun unknownDurationAndInvalidPositionsAreIgnored() {
        val skip = CreditsSkip(10) { error("Invalid playback time") }
        skip.onSeek(0, 1000, -9223372036854775807L)
        skip.onNext(0, 0)
        skip.onNext(-1, 1000)
        skip.onNext(duration + 1, duration)
        assertFalse(skip.completed)
    }
}
