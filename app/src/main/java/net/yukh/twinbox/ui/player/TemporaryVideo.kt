package net.yukh.twinbox.ui.player

/** A short-lived selection has no persistent share, URL, preview or resume card. */
internal class TemporaryVideo(val previous: String?, val next: String?) {
    var positionMs = 0L
        private set
    var watched = false
        private set

    fun save(position: Long) {
        if (position <= 0) return
        positionMs = position
        watched = false
    }

    fun finish() {
        positionMs = 0L
        watched = true
    }

    fun restart() {
        positionMs = 0L
        watched = false
    }
}
