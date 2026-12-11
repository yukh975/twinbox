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
    private fun firstRequestedSegment(forceOldOffset: Boolean, safeReserve: Boolean = false, bufferSec: Int = 30, count: Int = 30, seconds: Int = 2): Int {
        val server = ServerSocket(0)
        val closed = AtomicBoolean(false)
        val segment = AtomicInteger(-1)
        val requested = CountDownLatch(1)
        val playlist = buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:$seconds\n#EXT-X-MEDIA-SEQUENCE:0\n")
            repeat(count) { append("#EXTINF:$seconds.0,\nsegment$it.ts\n") }
        }.toByteArray()
        val worker = thread(isDaemon = true) {
            while (!closed.get()) {
                val socket = try { server.accept() } catch (_: Exception) { break }
                socket.use {
                    try {
                        val reader = it.getInputStream().bufferedReader()
                        val path = reader.readLine().split(' ')[1]
                        while (!reader.readLine().isNullOrEmpty()) { }
                        val index = Regex("segment(\\d+)\\.ts").find(path)?.groupValues?.get(1)?.toInt()
                        val body = if (index == null) playlist else byteArrayOf()
                        if (index != null && segment.compareAndSet(-1, index)) requested.countDown()
                        val status = if (index == null) "200 OK" else "404 Not Found"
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
                val item = MediaItem.Builder().setUri("http://127.0.0.1:${server.localPort}/live.m3u8")
                if (forceOldOffset) item.setLiveConfiguration(MediaItem.LiveConfiguration.Builder().setTargetOffsetMs(60_000).build())
                val source = HlsMediaSource.Factory(DefaultHttpDataSource.Factory()).createMediaSource(item.build())
                exo.setMediaSource(if (safeReserve) IptvLiveMediaSource(source, bufferSec) else source)
                exo.prepare()
                exo.playWhenReady = true
            }
            assertTrue("No HLS media request", requested.await(15, TimeUnit.SECONDS))
            return segment.get()
        } finally {
            instrumentation.runOnMainSync { player?.release() }
            closed.set(true)
            server.close()
            worker.join(1000)
        }
    }

    @Test fun thirtySecondReserveStartsNearLiveEdgeWithoutForcingOldSegments() {
        val old = firstRequestedSegment(forceOldOffset = true)
        val current = firstRequestedSegment(forceOldOffset = false)
        assertTrue("Old policy should request an old segment, got $old", old < 5)
        assertTrue("Default live start should request a recent segment, got $current", current >= 25)
    }
    @Test fun largeReserveStaysInsideShortLiveWindow() {
        assertEquals(3, firstRequestedSegment(false, true, 5, 6, 6))
        assertEquals(2, firstRequestedSegment(false, true, 30, 6, 6))
        assertEquals(2, firstRequestedSegment(false, true, 60, 6, 6))
    }
}
