package net.yukh.twinbox.ui.player

/** Все нажатия в серии отсчитываются от одной позиции, в том числе при смене направления. */
internal data class SkipSteps(
    val origin: Long,
    val count: Int = 0,
    val large: Boolean = false,
    // Switching step size moves the preview origin, but playback has not sought yet.
    val startPosition: Long = origin,
) {
    fun press(direction: Int, large: Boolean = this.large, duration: Long = 0L) =
        if (large == this.large) copy(count = count + direction)
        else copy(origin = target(duration), count = direction, large = large)

    fun target(duration: Long): Long {
        val n = kotlin.math.abs(count)
        val seconds = when {
            large -> n * VERTICAL_STEP_SECONDS
            n < normalSteps.size -> normalSteps[n]
            else -> normalSteps.last() * (n - normalSteps.lastIndex + 1L)
        }
        val offset = if (count < 0) -seconds else seconds
        return (origin + offset * 1000L).coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
    }

    companion object {
        const val DELAY_MS = 750L
        private const val VERTICAL_STEP_SECONDS = 5L * 60
        private val normalSteps = longArrayOf(0, 10, 30, 60, 180, 300, 600, 1800)
    }
}
