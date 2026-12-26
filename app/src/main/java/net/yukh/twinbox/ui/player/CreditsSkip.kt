package net.yukh.twinbox.ui.player

/** One instance per video. Only committed user actions can complete it early. */
internal class CreditsSkip(private val thresholdSec: Int, private val markWatched: () -> Unit) {
    var completed = false
        private set

    fun onSeek(fromMs: Long, targetMs: Long, durationMs: Long) {
        if (targetMs > fromMs) completeIfNearEnd(fromMs, durationMs)
    }

    fun onNext(positionMs: Long, durationMs: Long) = completeIfNearEnd(positionMs, durationMs)

    private fun completeIfNearEnd(positionMs: Long, durationMs: Long) {
        if (completed || durationMs <= 0 || positionMs !in 0L..durationMs) return
        if (thresholdSec > 0 && durationMs - positionMs <= thresholdSec * 1000L) {
            completed = true
            markWatched()
        }
    }
}
