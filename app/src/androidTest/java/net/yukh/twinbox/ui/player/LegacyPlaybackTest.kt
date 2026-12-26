package net.yukh.twinbox.ui.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.TwinboxApp
import net.yukh.twinbox.data.VideoViewMode
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.net.resolveRam
import org.junit.*
import java.io.File
import java.io.FilterInputStream
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.ConcurrentLinkedQueue

/** Generated 32-second fixtures in the test app's files directory. See tools/test-legacy.sh. */
class LegacyPlaybackTest {
    @get:Rule val compose = createComposeRule()

    @Test fun avi() = exercise("old.avi")
    @Test fun wmv() = exercise("old.wmv")
    @Test fun mpeg2() = exercise("old.mpg")
    @Test fun mpeg1() = exercise("vcd.mpg")
    @Test fun realVideo() = exercise("old.rm")
    @Test fun realPointer() = exercise("old.ram")
    @Test fun networkPointer() = exercise("network.ram")

    private fun exercise(name: String) {
        Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("legacySamples") == "yes")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val proxy = SmbProxy()
        val offsets = ConcurrentLinkedQueue<Long>()
        val bytes = AtomicLong()
        fun url(path: String): String {
            val file = File(context.filesDir, "legacy-tests/$path")
            check(file.isFile)
            return proxy.urlFor(path, file::length) { offset ->
                offsets.add(offset)
                object : FilterInputStream(file.inputStream().apply { channel.position(offset) }) {
                    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
                        val n = super.read(buffer, off, len)
                        if (n > 0) bytes.addAndGet(n.toLong())
                        return n
                    }
                }
            }
        }
        if (name == "network.ram") {
            File(context.filesDir, "legacy-tests/$name").writeText(url("old.rm") + "\n")
        }
        // Optional adb reverse endpoint to test a large mounted WMV without copying it to the device.
        val port = InstrumentationRegistry.getArguments().getString("legacyWmvPort")?.toInt()
        val uri = Uri.parse(when {
            name == "old.wmv" && port != null -> "http://127.0.0.1:$port/old.wmv"
            name.endsWith(".ram") -> runBlocking { resolveRam(name, url(name), ::url) }
            else -> url(name)
        })
        val player = compose.runOnUiThread { LegacyPlayer(context, true, name.substringAfterLast('.')) }
        val capture = ResumePreview((context.applicationContext as TwinboxApp).repo.previews)
        var failed = false
        var sessions = 0
        var subtitle: TrackChoice? = null
        fun await(label: String, condition: () -> Boolean): Long {
            val start = SystemClock.elapsedRealtime()
            while (SystemClock.elapsedRealtime() - start < 8500) {
                if (compose.runOnUiThread { !failed && condition() }) return SystemClock.elapsedRealtime() - start
                if (failed) break
                SystemClock.sleep(40)
            }
            error("$name $label error=$failed time=${player.currentPosition} length=${player.duration} " +
                "seekable=${player.canSeek} details=${player.details()} offsets=$offsets bytes=${bytes.get()}")
        }
        try {
            compose.setContent { LegacySurface(player, true, VideoViewMode.FIT, capture) }
            compose.runOnIdle {
                player.listen({ sessions++ }, {}, { tracks, _, _, _ ->
                    subtitle = tracks.firstOrNull { it.type == androidx.media3.common.C.TRACK_TYPE_TEXT }
                }, {}, { failed = true })
                player.open(uri, 0, "", 5)
            }
            val media = checkNotNull(player.native.media)
            try {
                val startup = await("playback") {
                    player.currentPosition > 0 && player.hasVideo && player.canSeek &&
                        media.stats.displayedPictures > 0 && media.stats.decodedAudio > 0
                }
                Log.i("TwinboxTest", "Start: $startup ms, ${bytes.get()} bytes, offsets=$offsets")
                fun jump(ms: Long, fast: Boolean = true): Long {
                    val before = media.stats.displayedPictures
                    compose.runOnUiThread { player.seekTo(ms, fast = fast) }
                    return await("seek $ms") {
                        player.currentPosition in (ms - 2500)..(ms + 2500) && media.stats.displayedPictures >= before + 3
                    }
                }
                if (name == "old.wmv" && player.duration > 30 * 60_000L) {
                    for (minute in listOf(5, 10, 15, 20, 25, 20, 15, 10, 5)) {
                        val target = minute * 60_000L
                        val elapsed = jump(target, fast = false)
                        val actual = player.currentPosition
                        Log.i("TwinboxTest", "Vertical seek: target=$target actual=$actual elapsed=$elapsed ms")
                        check(actual in target - 1000..target + 1000) { "Expected $target ms, got $actual" }
                    }
                }
                // For long WMV samples, exercise a real HTTP range outside VLC’s read-ahead buffer.
                val forward = jump(if (name == "old.wmv" && player.duration > 90_000L) player.duration / 2 else 22_000)
                val back = jump(5_000)
                compose.runOnUiThread { player.pause() }
                await("pause") { !player.native.isPlaying }
                val pos = player.currentPosition
                compose.runOnUiThread { player.play() }
                await("resume") { player.currentPosition > pos + 350 }
                if (InstrumentationRegistry.getArguments().getString("captions") == "yes") {
                    val before = player.currentPosition
                    compose.runOnUiThread { player.pick(checkNotNull(subtitle)) }
                    await("enable captions") {
                        player.native.spuTrack >= 0 && player.currentPosition > before + 300 && player.native.isPlaying
                    }
                    compose.runOnUiThread { player.pick(null) }
                    await("disable captions") { player.native.spuTrack < 0 && player.native.isPlaying }
                    check(sessions == 1)
                }
                Log.i("TwinboxTest", "$name start=$startup forward=$forward back=$back ms " +
                    "frames=${media.stats.displayedPictures} lost=${media.stats.lostPictures} offsets=$offsets bytes=${bytes.get()}")
            } finally {
                media.release()
            }
        } finally {
            compose.runOnUiThread { player.release() }
            proxy.clear()
        }
    }
}
