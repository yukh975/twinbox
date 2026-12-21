package net.yukh.twinbox.ui.player

import androidx.media3.common.Format
import androidx.media3.common.TrackGroup
import androidx.media3.exoplayer.source.TrackGroupArray
import androidx.media3.exoplayer.trackselection.FixedTrackSelection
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

    private fun select(control: LoadControl, width: Int, height: Int) {
        val group = TrackGroup(Format.Builder().setSampleMimeType("video/avc").setWidth(width).setHeight(height).build())
        control.onTracksSelected(PlayerId.UNSET, Timeline.EMPTY, MediaPeriodId(Any()), emptyArray(),
            TrackGroupArray(group), arrayOf(FixedTrackSelection(group, 0)))
    }

    @Test fun lowBufferWarningTracksActualReserveStrictlyBelowTenPercent() {
        for (seconds in listOf(2, 5, 10, 15, 20, 30, 45, 60)) {
            assertNull(lowBufferPercent(seconds * 100L, seconds))
            assertEquals(9, lowBufferPercent(seconds * 100L - 1, seconds))
            assertEquals(5, lowBufferPercent(seconds * 50L, seconds))
            assertEquals(0, lowBufferPercent(0L, seconds))
            assertNull(lowBufferPercent(seconds * 101L, seconds))
        }
    }

    @Test fun halfReserveOnlyForHighResolutionAndOnlyAtStartup() {
        for (seconds in listOf(2, 5, 15, 30, 45, 60)) {
            val control = iptvLoadControl(seconds, 32 * 1024 * 1024)
            control.onPrepared(PlayerId.UNSET)
            try {
                for ((w, h) in listOf(1920 to 1080, 3840 to 2160, 1440 to 1080)) {
                    select(control, w, h)
                    assertEquals(seconds * 500, control.startupMs)
                    assertEquals(50, bufferPercent(seconds * 250L, control.startupMs))
                    assertEquals(99, bufferPercent(seconds * 500L - 1, control.startupMs))
                    assertNull(bufferPercent(seconds * 500L, control.startupMs))
                    assertFalse(control.shouldStartPlayback(params(seconds * 500L - 1)))
                    assertTrue(control.shouldStartPlayback(params(seconds * 500L)))
                    assertTrue(control.shouldStartPlayback(params(5000, rebuffer = true)))
                    assertTrue(control.shouldStartPlayback(params(1000)))
                }
                for ((w, h) in listOf(720 to 576, 1280 to 720, -1 to -1)) {
                    select(control, w, h)
                    assertTrue(control.shouldStartPlayback(params(1000)))
                }
            } finally { control.onReleased(PlayerId.UNSET) }
        }
    }

    @Test fun startupFallsBackOnStallOrFullHeapBudget() {
        var time = 0L
        val budget = 4 * 1024 * 1024
        val control = IptvStartup(60_000, budget, 65_000) { time }
        control.onPrepared(PlayerId.UNSET)
        try {
            select(control, 3840, 2160)
            assertFalse(control.shouldStartPlayback(params(2000)))
            time += 9000
            assertFalse(control.shouldStartPlayback(params(3000)))
            time += 10000
            assertTrue(control.shouldStartPlayback(params(3000)))
            select(control, 1920, 1080)
            val a = control.allocator
            val blocks = Array(budget / a.individualAllocationLength) { a.allocate() }
            try { assertTrue(control.shouldStartPlayback(params(3000))) }
            finally { blocks.forEach { a.release(it) } }
        } finally { control.onReleased(PlayerId.UNSET) }
    }

    @Test fun unspecifiedResolutionKeepsFastStartAndBuffersAhead() {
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

    @Test fun fullBufferRefillsAsSoonAsPlaybackFreesSpace() {
        val control = iptvLoadControl(30, 32 * 1024 * 1024)
        control.onPrepared(PlayerId.UNSET)
        try {
            assertFalse(control.shouldContinueLoading(params(35_000)))
            assertTrue(control.shouldContinueLoading(params(34_900)))
            val allocator = control.allocator
            val blocks = Array(32 * 1024 * 1024 / allocator.individualAllocationLength) { allocator.allocate() }
            try {
                assertFalse(control.shouldContinueLoading(params(34_800)))
                allocator.release(blocks.last())
                assertTrue(control.shouldContinueLoading(params(34_700)))
            } finally { blocks.dropLast(1).forEach { allocator.release(it) } }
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
