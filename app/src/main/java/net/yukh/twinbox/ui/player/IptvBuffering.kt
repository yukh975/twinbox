package net.yukh.twinbox.ui.player

import androidx.media3.exoplayer.DefaultLoadControl

/** The setting is a forward-buffer target, not a delay before showing the channel. */
internal fun iptvLoadControl(bufferSeconds: Int, memoryBudgetBytes: Int): DefaultLoadControl {
    val reserveMs = bufferSeconds.coerceIn(2, 60) * 1000
    return DefaultLoadControl.Builder()
        .setBufferDurationsMs(
            reserveMs.coerceAtLeast(5_000),
            reserveMs.coerceAtLeast(5_000) + 5_000,
            1_000,
            reserveMs.coerceAtMost(5_000),
        )
        // A target is not preallocated. Actual use is also bounded by buffered time.
        .setTargetBufferBytes(memoryBudgetBytes)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
}

/** Leave half of the heap (and at least 32 MiB of current headroom) for UI/EPG. */
internal fun iptvMemoryBudget(heapLimitBytes: Long, heapUsedBytes: Long): Int {
    val mib = 1024L * 1024
    return minOf(96 * mib, heapLimitBytes / 2, heapLimitBytes - heapUsedBytes - 32 * mib)
        .coerceAtLeast(4 * mib).toInt()
}
