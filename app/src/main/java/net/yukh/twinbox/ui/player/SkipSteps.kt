package net.yukh.twinbox.ui.player

/** Все нажатия в серии отсчитываются от одной позиции, в том числе при смене направления. */
internal data class SkipSteps(val origin: Long, val count: Int = 0, val large: Boolean = false) {
    fun press(direction: Int) = copy(count = count + direction)

    fun target(duration: Long): Long {
        val n = kotlin.math.abs(count)
        val steps = if (large) largeSteps else normalSteps
        val seconds = if (n < steps.size) steps[n] else steps.last() * (n - steps.lastIndex + 1L)
        val offset = if (count < 0) -seconds else seconds
        return (origin + offset * 1000L).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }

    companion object {
        const val DELAY_MS = 750L
        private val largeSteps = longArrayOf(0, 60, 180, 300, 600, 1800)
        private val normalSteps = longArrayOf(0, 10, 30, 60, 180, 300, 600, 1800)
    }
}
