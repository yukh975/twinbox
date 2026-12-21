package net.yukh.twinbox

import net.yukh.twinbox.ui.player.CreditsSkip
import net.yukh.twinbox.ui.player.SkipSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CreditsSkipTest {
    private val duration = 1_800_000L

    @Test fun bothActionsUseTheInclusiveTenSecondBoundaryBeforeTheAction() {
        for (remaining in listOf(11_000L, 10_001L, 10_000L, 9_000L)) {
            val position = duration - remaining
            val watched = mutableListOf<String>()
            val seek = CreditsSkip { watched.add("seek") }
            val next = CreditsSkip { watched.add("next") }
            seek.onSeek(position, position + 1_000L, duration)
            next.onNext(position, duration)
            val expected = if (remaining <= 10_000L) listOf("seek", "next") else emptyList()
            assertEquals("remaining=$remaining", expected, watched)
        }
    }

    @Test fun reachingTheCreditsRewindingAndStayingInPlaceDoNotCount() {
        val skip = CreditsSkip { error("Unexpected completion") }
        val position = duration - 9_000L
        skip.onSeek(duration - 11_000L, position, duration)
        skip.onSeek(position, position, duration)
        skip.onSeek(position, position - 1_000L, duration)
        assertFalse(skip.completed)
    }

    @Test fun changingStepSizeUsesPlaybackPositionBeforeTheFirstPress() {
        val series = SkipSteps(duration - 11_000L).press(1).press(1, large = true, duration = duration)
        assertEquals(duration, series.target(duration))
        val skip = CreditsSkip { error("Preview position is not the start position") }
        skip.onSeek(series.startPosition, series.target(duration), duration)
        assertFalse(skip.completed)
    }

    @Test fun completionBelongsOnlyToTheCurrentEpisodeAndIsReportedOnce() {
        val watched = mutableListOf<Int>()
        val first = CreditsSkip { watched.add(1) }
        val second = CreditsSkip { watched.add(2) }
        first.onSeek(duration - 9_000L, duration - 5_000L, duration)
        first.onNext(duration - 5_000L, duration)
        assertTrue(first.completed)
        assertFalse(second.completed)
        assertEquals(listOf(1), watched)
    }

    @Test fun unknownDurationAndInvalidPositionsAreIgnored() {
        val skip = CreditsSkip { error("Invalid playback time") }
        skip.onSeek(0, 1000, -9223372036854775807L)
        skip.onNext(0, 0)
        skip.onNext(-1, 1000)
        skip.onNext(duration + 1, duration)
        assertFalse(skip.completed)
    }
}
