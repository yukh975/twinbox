package net.yukh.twinbox.ui.player

import android.view.KeyEvent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import net.yukh.twinbox.R
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.ui.common.isTvContext
import org.junit.*
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlayerMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test fun liveControls() = exercise(true)
    @Test fun fileControls() = exercise(false)

    @Test fun verticalFileSeek() = exercise(live = false, smb = true, seek = true)

    @Test fun smbRemoteControls() = exercise(live = false, smb = true)

    @Test fun playAllOverridesAutoNextForOneSession() = exercise(live = false, smb = true, playAll = true)

    @Test fun smbDoubleTapWithControls() = exercise(false, smb = true, touch = true)
    @Test fun smbDoubleTapWithoutControls() = exercise(false, smb = true, touch = true, hide = true)
    @Test fun liveDoubleTapWithControls() = exercise(true, touch = true)

    private fun exercise(
        live: Boolean,
        smb: Boolean = false,
        playAll: Boolean = false,
        seek: Boolean = false,
        touch: Boolean = false,
        hide: Boolean = false,
    ) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        Assume.assumeTrue(if (touch) !isTvContext(context) else playAll || isTvContext(context))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        val before = repo.state.value
        val file = context.cacheDir.resolve("test-menu.wav")
        try {
            // Local silence keeps the test independent of the LAN and IPTV providers.
            val size = 8000 * (if (seek) 45 * 60 else if (playAll) 4 else 60)
            val audio = ByteBuffer.allocate(if (seek) 44 else 44 + size).order(ByteOrder.LITTLE_ENDIAN)
            audio.put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(8000)
                .putShort(1).putShort(8).put("data".toByteArray()).putInt(size)
            audio.array().fill(128.toByte(), 44)
            file.writeBytes(audio.array())
            // Sparse WAV for testing long skips without loading minutes of data into memory.
            if (seek) RandomAccessFile(file, "rw").use { it.setLength(44L + size) }
            val url = file.toURI().toString()
            repo.setStreamInfo(true)
            val seconds = if (live) 3 else 6
            repo.setOsdSeconds(seconds)
            if (live) {
                val field = AppRepo::class.java.getDeclaredField("_channels").apply { isAccessible = true }
                @Suppress("UNCHECKED_CAST")
                val channels = field.get(repo) as MutableStateFlow<List<TvChannel>>
                channels.value = listOf(TvChannel("test", "Fixture", url), TvChannel("other", "Other", url))
                compose.waitUntil(5000) { repo.channels.value.isNotEmpty() }
            }
            val proxy = SmbProxy()
            val channel = mutableStateOf(if (live) "test" else null)
            val queue = if (playAll) VideoQueue("fixture", listOf("a.wav", "b.wav"), false, false) else null
            if (playAll) repo.setAutoNext(false)
            val exited = mutableStateOf(false)
            compose.setContent {
                key(channel.value, queue?.generation) {
                    // Use the SMB route arguments with a local media URL in place of a real server.
                    PlayerScreen(repo, proxy, channel.value, if (smb) "fixture" else null,
                        if (smb) queue?.current ?: file.name else null, { exited.value = true }, { channel.value = it.id }, {},
                        queue = queue,
                        networkMedia = if (live) null else NetworkMedia(url, "Fixture"))
                }
            }
            val pause = context.getString(R.string.pause)
            if (touch) {
                val player = compose.onRoot()
                val title = "Fixture"
                compose.onNodeWithText(title, substring = true).assertExists()
                if (hide) {
                    player.performTouchInput { click(center) }
                    compose.mainClock.advanceTimeBy(500)
                    compose.onNodeWithText(title, substring = true).assertDoesNotExist()
                    check(!exited.value)
                }
                player.performTouchInput { doubleClick(center) }
                compose.runOnIdle { check(exited.value) { "Double tap did not close playback" } }
                return
            }
            fun button() = compose.onNodeWithText(pause)
            fun press(key: Int) { inst.sendKeyDownUpSync(key); compose.waitForIdle() }
            if (seek) {
                compose.waitUntil(10000) { compose.onAllNodesWithText("45:00").fetchSemanticsNodes().isNotEmpty() }
                press(KeyEvent.KEYCODE_MEDIA_PAUSE)
                compose.mainClock.advanceTimeBy(700)
                // Keep playback paused so each preview and the committed timestamp are comparable.
                fun displayedSeconds(): Int {
                    val clocks = compose.onAllNodes(hasText(":", substring = true)).fetchSemanticsNodes()
                        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
                        .map { it.text }.filter { it.matches(Regex("[0-9]+:[0-9]{2}")) && it != "45:00" }
                    val (minutes, seconds) = clocks.single().split(":")
                    return minutes.toInt() * 60 + seconds.toInt()
                }
                val start = displayedSeconds()
                fun jump(key: Int, minutes: Int) {
                    press(key)
                    val actual = displayedSeconds()
                    check(actual == start + minutes * 60) { "Expected $minutes min from $start, got $actual s" }
                }
                for (n in 1..5) jump(KeyEvent.KEYCODE_DPAD_UP, 5 * n)
                compose.mainClock.advanceTimeBy(1500)
                check(displayedSeconds() == start + 25 * 60)
                for (n in 1..4) jump(KeyEvent.KEYCODE_DPAD_DOWN, 25 - 5 * n)
                compose.mainClock.advanceTimeBy(1500)
                check(displayedSeconds() == start + 5 * 60)
                return
            }
            if (queue != null) {
                compose.waitUntil(6000) { compose.onAllNodesWithContentDescription(pause).fetchSemanticsNodes().isNotEmpty() }
                compose.onNodeWithContentDescription(context.getString(R.string.video_queue)).performClick()
                compose.onNodeWithText(context.getString(R.string.video_order)).performClick()
                compose.onNodeWithText(context.getString(R.string.ph_repeat)).performClick()
                compose.waitForIdle()
                check(queue.shuffle && queue.repeatAll && queue.generation == 0)
                compose.onNodeWithText(context.getString(R.string.ph_repeat)).performClick()
                compose.onNodeWithText(context.getString(R.string.close)).performClick()
                compose.waitUntil(10000) { queue.generation == 1 }
                check(queue.current == "b.wav" && !exited.value)
                compose.waitUntil(10000) { exited.value }
                check(queue.generation == 1 && !repo.state.value.autoNext)
                return
            }
            compose.waitUntil(6000) { compose.onAllNodesWithText(pause).fetchSemanticsNodes().isNotEmpty() }
            fun assertAutoHide(timeout: Int) {
                compose.mainClock.advanceTimeBy(timeout * 1000L - 600)
                button().assertExists()
                compose.mainClock.advanceTimeBy(1000)
                button().assertDoesNotExist()
            }
            assertAutoHide(seconds)
            if (smb) {
                val play = context.getString(R.string.play)
                fun focused(label: String) = compose.onNodeWithContentDescription(label).assertIsFocused()
                val ok = KeyEvent.KEYCODE_DPAD_CENTER
                press(ok)
                focused(pause)
                press(ok)
                focused(play)
                compose.mainClock.advanceTimeBy(seconds * 1000L + 400)
                focused(play)
                press(ok)
                focused(pause)
                compose.mainClock.advanceTimeBy(seconds * 1000L + 400)
                focused(pause)
                press(KeyEvent.KEYCODE_BACK)
                button().assertDoesNotExist()

                // Send both presses without waiting for a rendered frame between them.
                inst.sendKeyDownUpSync(ok)
                inst.sendKeyDownUpSync(ok)
                compose.waitForIdle()
                focused(play)
                press(KeyEvent.KEYCODE_BACK)
                compose.onNodeWithContentDescription(play).assertDoesNotExist()
                press(KeyEvent.KEYCODE_ENTER)
                focused(play)
                press(KeyEvent.KEYCODE_ENTER)
                focused(pause)
                press(KeyEvent.KEYCODE_BACK)
                button().assertDoesNotExist()
                return
            }
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertAutoHide(seconds)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            if (live) button().assertIsFocused()
            else compose.onNodeWithContentDescription(pause).assertIsFocused()
            press(KeyEvent.KEYCODE_DPAD_RIGHT)
            compose.mainClock.advanceTimeBy(seconds * 1000L + 400)
            button().assertExists()
            press(KeyEvent.KEYCODE_DPAD_UP)
            compose.mainClock.advanceTimeBy(seconds * 1000L + 400)
            button().assertDoesNotExist()
            if (live) {
                repo.setOsdSeconds(10)
                compose.waitForIdle()
                press(KeyEvent.KEYCODE_DPAD_RIGHT)
                compose.waitUntil(5000) { channel.value == "other" }
                assertAutoHide(10)
            }
        } finally {
            if (playAll) repo.setAutoNext(before.autoNext)
            repo.setStreamInfo(before.showStreamInfo)
            repo.setOsdSeconds(before.osdSeconds)
            scope.cancel()
            file.delete()
        }
    }
}
