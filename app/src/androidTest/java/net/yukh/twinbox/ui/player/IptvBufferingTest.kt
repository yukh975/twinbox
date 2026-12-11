package net.yukh.twinbox.ui.player

import androidx.media3.common.C
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class IptvBufferingTest {
    private fun params(ms: Long, rebuffer: Boolean = false) = LoadControl.Parameters(
        PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(Any()), 0L, ms * 1000,
        1f, true, rebuffer, C.TIME_UNSET,
    )

    @Test fun largeReserveDoesNotDelayStartupButStillBuffersAhead() {
        val control = iptvLoadControl(60, memoryBudgetBytes = 96 * 1024 * 1024)
        control.onPrepared(PlayerId.UNSET)
        try {
            assertFalse(control.shouldStartPlayback(params(500)))
            assertTrue(control.shouldStartPlayback(params(1_000)))
            assertTrue(control.shouldContinueLoading(params(30_000)))
            assertFalse(control.shouldContinueLoading(params(65_000)))
            assertFalse(control.shouldStartPlayback(params(1_000, rebuffer = true)))
            assertTrue(control.shouldStartPlayback(params(5_000, rebuffer = true)))
        } finally { control.onReleased(PlayerId.UNSET) }
    }

    @Test fun smallReserveDoesNotLoadFiftySeconds() {
        val control = iptvLoadControl(2, memoryBudgetBytes = 32 * 1024 * 1024)
        control.onPrepared(PlayerId.UNSET)
        try {
            assertTrue(control.shouldStartPlayback(params(1_000)))
            assertTrue(control.shouldStartPlayback(params(2_000, rebuffer = true)))
            assertFalse(control.shouldContinueLoading(params(10_000)))
        } finally { control.onReleased(PlayerId.UNSET) }
    }

    @Test fun memoryTargetStopsLoadingEvenWhenLargeReserveIsNotFull() {
        for (budgetMiB in listOf(32, 96)) {
            val control = iptvLoadControl(60, budgetMiB * 1024 * 1024)
            control.onPrepared(PlayerId.UNSET)
            val allocator = control.allocator
            val target = budgetMiB * 1024 * 1024
            val allocations = Array(target / allocator.individualAllocationLength) { allocator.allocate() }
            try {
                assertFalse(control.shouldContinueLoading(params(10_000)))
            } finally {
                allocations.forEach { allocator.release(it) }
                control.onReleased(PlayerId.UNSET)
            }
        }
    }
    @Test fun highBitrateReserveFitsWithinSafeHeapBudget() {
        val mib = 1024L * 1024
        val budget = iptvMemoryBudget(192 * mib, 50 * mib)
        assertEquals((96 * mib).toInt(), budget)
        assertTrue(budget.toLong() >= 17_300_000L * 30 / 8)
        assertTrue(iptvMemoryBudget(192 * mib, 150 * mib) <= 10 * mib)
        val control = iptvLoadControl(30, budget)
        control.onPrepared(PlayerId.UNSET)
        val allocator = control.allocator
        val allocations = Array((65 * mib / allocator.individualAllocationLength).toInt()) { allocator.allocate() }
        try {
            assertTrue(control.shouldContinueLoading(params(25_000)))
        } finally {
            allocations.forEach { allocator.release(it) }
            control.onReleased(PlayerId.UNSET)
        }
    }
}
