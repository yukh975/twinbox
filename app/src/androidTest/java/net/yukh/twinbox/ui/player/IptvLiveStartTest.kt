package net.yukh.twinbox.ui.player

import androidx.media3.common.MediaItem
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.ServerSocket
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.concurrent.thread

@RunWith(AndroidJUnit4::class)
class IptvLiveStartTest {
    /** A live list may still advertise old segments that the server has removed. */
    private fun firstRequestedSegment(
        forceOldOffset: Boolean, safeReserve: Boolean = false, bufferSec: Int = 30,
        count: Int = 30, seconds: Int = 2, target: Int = seconds,
        verifyBuffer: Boolean = false, conservativeStart: Boolean = false, pauseToFill: Boolean = false, rolling: Boolean = false, latePause: Boolean = false,
    ): Int {
        val server = ServerSocket(0)
        val closed = AtomicBoolean(false)
        val segment = AtomicInteger(-1)
        val latest = AtomicInteger(-1)
        val requested = CountDownLatch(1)
        val allowMore = CountDownLatch(if (pauseToFill) 1 else 0)
        fun playlist(first: Int) = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$target\n#EXT-X-MEDIA-SEQUENCE:$first\n")
            repeat(count) { append("#EXTINF:$seconds.0,\nsegment${first + it}.ts\n") }
        }.toByteArray()
        // Silent stereo AAC-LC frame at 48 kHz, repeated for each local segment.
        val frame = android.util.Base64.decode("//FMgAG//CEQBGCMHA==", 0)
        val audio = ByteArray(frame.size * (seconds * 48000 / 1024)) { frame[it % frame.size] }
        val worker = thread(isDaemon = true) {
            var start = 0L
            while (!closed.get()) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                socket.use {
                    try {
                        val reader = it.getInputStream().bufferedReader()
                        val path = reader.readLine().split(' ')[1]
                        while (!reader.readLine().isNullOrEmpty()) { }
                        val index = Regex("segment(\\d+)\\.ts").find(path)?.groupValues?.get(1)?.toInt()
                        if (index != null && segment.get() >= 0) allowMore.await(10, TimeUnit.SECONDS)
                        val body = if (index == null) {
                            val now = android.os.SystemClock.elapsedRealtime()
                            if (start == 0L) start = now
                            playlist(((now - start) / (seconds * 1000L)).toInt())
                        } else if (verifyBuffer) audio else byteArrayOf()
                        if (index != null) latest.set(index)
                        if (index != null && segment.compareAndSet(-1, index)) requested.countDown()
                        val status = if (index == null || verifyBuffer) "200 OK" else "404 Not Found"
                        val header = "HTTP/1.1 $status\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                        it.getOutputStream().write(header.toByteArray() + body)
                    } catch (_: Exception) { }
                }
            }
        }
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        var player: ExoPlayer? = null
        try {
            instrumentation.runOnMainSync {
                val exo = ExoPlayer.Builder(instrumentation.targetContext)
                    .setLoadControl(iptvLoadControl(bufferSec, 96 * 1024 * 1024)).build()
                player = exo
                if (!latePause) exo.addListener(PausedLiveWindow(exo))
                val item = MediaItem.Builder().setUri("http://127.0.0.1:${server.localPort}/live.m3u8")
                if (forceOldOffset) item.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(60_000).build())
                val source = HlsMediaSource.Factory(DefaultHttpDataSource.Factory()).createMediaSource(item.build())
                exo.setMediaSource(if (safeReserve) IptvLiveMediaSource(source, bufferSec, conservativeStart) else source)
                exo.prepare()
                exo.playWhenReady = true
            }
            assertTrue("No HLS media request", requested.await(15, TimeUnit.SECONDS))
            if (verifyBuffer) {
                var pausedAt = 0L
                if (pauseToFill) {
                    val deadline = System.currentTimeMillis() + 6000
                    while (pausedAt < 100 && System.currentTimeMillis() < deadline) {
                        instrumentation.runOnMainSync {
                            if (player!!.isPlaying && player!!.currentPosition >= 100) {
                                player!!.pause()
                                pausedAt = player!!.currentPosition
                                assertTrue(player!!.totalBufferedDuration < 3000)
                            }
                        }
                        Thread.sleep(50)
                    }
                    assertTrue("Did not start on the first segment", pausedAt >= 100)
                    // The playback thread acknowledges pause asynchronously.
                    instrumentation.runOnMainSync {
                        assertFalse(player!!.isPlaying)
                        pausedAt = player!!.currentPosition
                    }
                    allowMore.countDown()
                }
                var buffered = 0L
                val required = minOf(count * seconds, bufferSec) * 1000L - 1000
                val until = System.currentTimeMillis() + 8000
                while (buffered < required && System.currentTimeMillis() < until) {
                    instrumentation.runOnMainSync { buffered = maxOf(buffered, player!!.totalBufferedDuration) }
                    Thread.sleep(50)
                }
                assertTrue("Peak buffered duration: $buffered ms", buffered >= required)
                if (rolling) {
                    if (latePause) {
                        Thread.sleep(18_000)
                        instrumentation.runOnMainSync {
                            val exo = player!!
                            assertTrue(exo.currentPosition + exo.totalBufferedDuration < 0)
                            exo.addListener(PausedLiveWindow(exo))
                        }
                        Thread.sleep(6_000)
                    } else Thread.sleep(22_000)
                    val before = latest.get()
                    instrumentation.runOnMainSync {
                        assertFalse(player!!.playWhenReady)
                        assertTrue("Paused buffer: ${player!!.totalBufferedDuration}", player!!.totalBufferedDuration >= 7000)
                        player!!.play()
                    }
                    repeat(24) {
                        Thread.sleep(500)
                        instrumentation.runOnMainSync {
                            assertNull(player!!.playerError)
                            assertTrue("Playing buffer: ${player!!.totalBufferedDuration}", player!!.totalBufferedDuration > 5000)
                        }
                    }
                    assertTrue("Expected new requests while playing", latest.get() >= before + 4)
                } else if (pauseToFill) {
                    instrumentation.runOnMainSync {
                        assertTrue(kotlin.math.abs(pausedAt - player!!.currentPosition) < 50)
                        assertFalse(player!!.playWhenReady)
                        player!!.play()
                    }
                    Thread.sleep(750)
                    instrumentation.runOnMainSync {
                        assertTrue(player!!.isPlaying)
                        assertTrue(player!!.currentPosition in (pausedAt + 1)..(pausedAt + 2500))
                        assertTrue(player!!.totalBufferedDuration > 40_000)
                    }
                }
            }
            return segment.get()
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            allowMore.countDown()
            closed.set(true)
            server.close()
            worker.join(1000)
        }
    }

    @Test fun expiredTailRestartsLoadingWhileStillPaused() {
        firstRequestedSegment(false, true, 5, 6, 2, verifyBuffer = true, pauseToFill = true,
            rolling = true, latePause = true)
    }

    @Test fun rollingPauseKeepsLoadingThroughResume() {
        firstRequestedSegment(false, true, 5, 6, 2, verifyBuffer = true, pauseToFill = true, rolling = true)
    }

    @Test fun thirtySecondReserveStartsNearLiveEdgeWithoutForcingOldSegments() {
        val old = firstRequestedSegment(forceOldOffset = true)
        val current = firstRequestedSegment(forceOldOffset = false)
        assertTrue("Old policy should request an old segment, got $old", old < 5)
        assertTrue("Default live start should request a recent segment, got $current", current >= 25)
    }
    @Test fun fortyFiveSecondsCanActuallyLoadOnALongWindow() {
        assertEquals(7, firstRequestedSegment(false, true, 45, 30, 2, verifyBuffer = true))
    }

    @Test fun pauseFillsBufferAndResumeKeepsThePosition() {
        firstRequestedSegment(false, true, 45, 30, 2, verifyBuffer = true, pauseToFill = true)
    }

    @Test fun sixtySecondSettingLoadsTheWholeMinute() {
        assertEquals(0, firstRequestedSegment(false, true, 60, 30, 2, verifyBuffer = true))
    }

    @Test fun useActualSegmentBoundariesWhenTargetDurationIsLong() {
        assertEquals(1, firstRequestedSegment(false, true, 45, 10, 5, target = 10))
    }

    @Test fun largeReserveStaysInsideShortLiveWindow() {
        assertEquals(3, firstRequestedSegment(false, true, 5, 6, 6))
        assertEquals(2, firstRequestedSegment(false, true, 30, 6, 6))
        assertEquals(0, firstRequestedSegment(false, true, 45, 6, 6, verifyBuffer = true))
        assertEquals(0, firstRequestedSegment(false, true, 60, 6, 6))
        assertEquals(2, firstRequestedSegment(false, true, 45, 6, 6, conservativeStart = true))
    }
}
