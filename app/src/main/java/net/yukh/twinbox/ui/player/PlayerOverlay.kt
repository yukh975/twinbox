package net.yukh.twinbox.ui.player

/** Shared by all sources. A saved stream-info preference changes content, never the timeout. */
internal enum class PlayerOverlay {
    HIDDEN, STARTUP, MANUAL, SEEK, PINNED_INFO;

    fun timeoutMillis(seconds: Int, barFocused: Boolean, visible: Boolean): Long? = when {
        !visible || this == HIDDEN || this == PINNED_INFO -> null
        barFocused && this != STARTUP -> null
        else -> seconds * 1_000L
    }
}
