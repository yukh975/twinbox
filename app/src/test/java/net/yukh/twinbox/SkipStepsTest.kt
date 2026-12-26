package net.yukh.twinbox

import net.yukh.twinbox.ui.player.SkipSteps
import org.junit.Assert.assertEquals
import org.junit.Test

class SkipStepsTest {
    @Test fun eachVerticalPressAddsFiveMinutesInBothDirections() {
        for (direction in listOf(-1, 1)) {
            val origin = 7_200_000L
            var steps = SkipSteps(origin, large = true)
            for (minutes in 5..100 step 5) {
                steps = steps.press(direction)
                assertEquals(origin + direction * minutes * 60_000L, steps.target(15_000_000))
            }
            assertEquals(origin + direction * 10_000L, SkipSteps(origin).press(direction).target(15_000_000))
        }
    }

    @Test fun reversingAndChangingAxesUseTheDisplayedPosition() {
        val duration = 6_000_000L
        val steps = SkipSteps(1_000_000L).press(1).press(1, large = true, duration = duration)
        assertEquals(1_310_000L, steps.target(duration))
        assertEquals(1_610_000L, steps.press(1).target(duration))
        assertEquals(1_310_000L, steps.press(1).press(-1).target(duration))
        assertEquals(1_300_000L, steps.press(-1, large = false, duration = duration).target(duration))
        assertEquals(1_000_000L, steps.startPosition)
    }

    @Test fun verticalStepsRespectFileBoundsAndDirectionChanges() {
        val steps = SkipSteps(60_000, large = true)
        assertEquals(0L, steps.press(-1).target(100_000))
        assertEquals(100_000L, steps.press(1).target(100_000))
        assertEquals(60_000L, steps.press(1).press(-1).target(100_000))
    }
}
