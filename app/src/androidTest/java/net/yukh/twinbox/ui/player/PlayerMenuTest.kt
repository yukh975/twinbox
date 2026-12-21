package net.yukh.twinbox.ui.player

import android.view.KeyEvent
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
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
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PlayerMenuTest {
    @get:Rule val compose = createComposeRule()

    @Test fun liveControls() = exercise(true)
    @Test fun fileControls() = exercise(false)

    private fun exercise(live: Boolean) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        Assume.assumeTrue(isTvContext(context))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        val before = repo.state.value
        val file = context.cacheDir.resolve("test-menu.wav")
        try {
            // Local silence keeps the test independent of the LAN and IPTV providers.
            val size = 8000 * 60
            val audio = ByteBuffer.allocate(44 + size).order(ByteOrder.LITTLE_ENDIAN)
            audio.put("RIFF".toByteArray()).putInt(size + 36).put("WAVEfmt ".toByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(8000)
                .putShort(1).putShort(8).put("data".toByteArray()).putInt(size)
            audio.array().fill(128.toByte(), 44)
            file.writeBytes(audio.array())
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
            compose.setContent {
                key(channel.value) {
                    PlayerScreen(repo, proxy, channel.value, null, null, {}, { channel.value = it.id }, {},
                        networkMedia = if (live) null else NetworkMedia(url, "Fixture"))
                }
            }
            val pause = context.getString(R.string.pause)
            fun button() = compose.onNodeWithText(pause)
            fun press(key: Int) { inst.sendKeyDownUpSync(key); compose.waitForIdle() }
            compose.waitUntil(6000) { compose.onAllNodesWithText(pause).fetchSemanticsNodes().isNotEmpty() }
            fun assertAutoHide(timeout: Int) {
                compose.mainClock.advanceTimeBy(timeout * 1000L - 600)
                button().assertExists()
                compose.mainClock.advanceTimeBy(1000)
                button().assertDoesNotExist()
            }
            assertAutoHide(seconds)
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
            repo.setStreamInfo(before.showStreamInfo)
            repo.setOsdSeconds(before.osdSeconds)
            scope.cancel()
            file.delete()
        }
    }
}
