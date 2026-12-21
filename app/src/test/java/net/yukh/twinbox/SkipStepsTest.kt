package net.yukh.twinbox

import net.yukh.twinbox.ui.player.SkipSteps
import org.junit.Assert.assertEquals
import org.junit.Test

class SkipStepsTest {
    @Test fun verticalStepsStartAtFiveMinutesInBothDirections() {
        for (direction in listOf(-1, 1)) {
            val origin = 4_000_000L
            var steps = SkipSteps(origin, large = true)
            for (minutes in listOf(5, 10, 15, 30, 60)) {
                steps = steps.press(direction)
                assertEquals(origin + direction * minutes * 60_000L, steps.target(9_000_000))
            }
            assertEquals(origin + direction * 10_000L, SkipSteps(origin).press(direction).target(9_000_000))
        }
    }

    @Test fun verticalStepsRespectFileBoundsAndDirectionChanges() {
        val steps = SkipSteps(60_000, large = true)
        assertEquals(0L, steps.press(-1).target(100_000))
        assertEquals(100_000L, steps.press(1).target(100_000))
        assertEquals(60_000L, steps.press(1).press(-1).target(100_000))
    }
}
