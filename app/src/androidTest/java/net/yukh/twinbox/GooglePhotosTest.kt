package net.yukh.twinbox

import android.graphics.Bitmap
import android.view.KeyEvent
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.delay
import net.yukh.twinbox.google.*
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.ui.device.GooglePhotosScreen
import org.junit.Rule
import org.junit.Test

class GooglePhotosTest {
    @get:Rule val compose = createComposeRule()
    private val inst get() = InstrumentationRegistry.getInstrumentation()
    private fun press(key: Int) { inst.sendKeyDownUpSync(key); compose.waitForIdle() }
    private fun waitText(name: String) = compose.waitUntil(9000) {
        compose.onAllNodesWithText(name, substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    @Test fun pairAndView() = exercise(false)
    @Test fun gridAndPlayAll() = exercise(true)

    private fun exercise(grid: Boolean) {
        val repo = (inst.targetContext.applicationContext as TwinboxApp).repo
        val proxy = SmbProxy()
        val prev = repo.state.value
        val sent = AtomicReference<ByteArray>()
        val deleted = AtomicBoolean()
        val played = AtomicBoolean()
        val viewed = AtomicBoolean()
        val img = ByteArrayOutputStream().apply {
            Bitmap.createBitmap(80,60,Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG,100,this)
        }.toByteArray()
        // The default credits window is 60 s. A shorter clip should be marked watched
        // on Next instead of prompting to resume when returning to it.
        val size = 8000 * 90
        val wav = ByteBuffer.allocate(size + 44).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(size+36).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(8000).putShort(1).putShort(8)
            .put("data".toByteArray()).putInt(size).array().apply { fill(128.toByte(),44) }
        val picker = PhotosPicker(transport = {url,auth,method ->
            when {
                method == "DELETE" -> { deleted.set(auth == "temporary"); byteArrayOf() }
                url.endsWith("/pair") -> """{"read":"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA","write":"AAECAwQFBgcICQoLDA0ODxAREhMUFRYX"}""".toByteArray()
                url.endsWith("/take") -> sent.get() ?: byteArrayOf()
                url.endsWith("/sessions/fake") -> """{"mediaItemsSet":true}""".toByteArray()
                else -> """{"mediaItems":[{"type":"PHOTO","createTime":"2025-10-11T12:00:00Z","mediaFile":{"filename":"camera.jpg","baseUrl":"https://lh3.googleusercontent.com/fake"}},{"type":"VIDEO","mediaFile":{"filename":"clip.mp4","baseUrl":"https://lh3.googleusercontent.com/film"}},{"type":"VIDEO","mediaFile":{"filename":"second.mp4","baseUrl":"https://lh3.googleusercontent.com/second"}}]}""".toByteArray()
            }
        }, connect = {url,_,auth,range ->
            check(auth=="temporary")
            val bytes = if (url.endsWith("=dv")) {
                if (range != "bytes=0-0") played.set(true)
                wav
            } else {
                if (url.endsWith("=w3840-h3840")) viewed.set(true)
                img
            }
            val offset = range?.substringAfter("bytes=")?.substringBefore('-')?.toInt() ?: 0
            val last = if (range == "bytes=0-0") 0 else bytes.lastIndex
            object: HttpURLConnection(URL(url)) {
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun connect() {}
                override fun getResponseCode() = if (range == null) 200 else 206
                override fun getHeaderField(name: String) =
                    if (name == "Content-Range") "bytes $offset-$last/${bytes.size}" else null
                override fun getContentLengthLong() = (last - offset + 1).toLong()
                override fun getInputStream() = bytes.inputStream(offset, last - offset + 1)
            }
        },wait={delay(100)})
        var visible by mutableStateOf(true)
        try {
            repo.setPhotos(prev.photos.copy(filename=true, grid=grid))
            compose.setContent {
                if (visible) GooglePhotosScreen(repo,proxy,{picker}) { visible=false }
            }
            waitText("00001")
            val shot = compose.onRoot().captureToImage().asAndroidBitmap().copy(Bitmap.Config.ARGB_8888,false)
            val pixels = IntArray(shot.width * shot.height)
            shot.getPixels(pixels,0,shot.width,0,0,shot.width,shot.height)
            val link = QRCodeReader().decode(BinaryBitmap(HybridBinarizer(RGBLuminanceSource(shot.width,shot.height,pixels)))).text
            check(link.startsWith(PAIR_SITE+"#"))
            val grant = """{"access":"temporary","id":"fake","seconds":3600}"""
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(Base64.getUrlDecoder().decode(link.substringAfterLast('.')),"AES"))
            cipher.updateAAD(link.substringAfter('#').substringBefore('.').toByteArray())
            sent.set(cipher.iv + cipher.doFinal(grant.toByteArray()))
            waitText("camera.jpg")
            compose.onNodeWithText("camera.jpg").assertIsFocused()
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitUntil(8000) { viewed.get() }
            waitText("camera.jpg")
            press(KeyEvent.KEYCODE_BACK)
            waitText("clip.mp4")
            compose.onNodeWithText(appText(R.string.ph_show)).performClick()
            compose.onNodeWithText(appText(R.string.play)).performClick()
            waitText("camera.jpg")
            press(KeyEvent.KEYCODE_BACK)
            waitText("clip.mp4")
            if (grid) {
                compose.onNodeWithText(appText(R.string.video_all)).performClick()
                compose.onNodeWithText(appText(R.string.ph_repeat)).performClick()
                compose.onNodeWithText(appText(R.string.play)).performClick()
            } else compose.onNodeWithText("clip.mp4").performClick()
            compose.waitUntil(12000) { played.get() }
            compose.waitForIdle()
            if (grid) compose.onNodeWithContentDescription(appText(R.string.video_queue)).assertExists()
            else {
                // Wait for progress in the decoder, not just the initial HTTP probe.
                compose.waitUntil(10000) {
                    (1..5).any { compose.onAllNodesWithText("0:0$it").fetchSemanticsNodes().isNotEmpty() }
                }
            }
            compose.onNodeWithContentDescription(appText(R.string.next)).performClick()
            waitText("second.mp4")
            val previous = compose.onNodeWithContentDescription(appText(R.string.previous))
            previous.assertExists()
            if (!grid) {
                previous.performClick()
                waitText(appText(R.string.resume_playback))
                compose.onNodeWithText(appText(R.string.resume_at), substring = true).performClick()
                compose.waitUntil(8000) {
                    compose.onAllNodesWithText(appText(R.string.resume_playback)).fetchSemanticsNodes().isEmpty() &&
                        (1..8).any { compose.onAllNodesWithText("0:0$it").fetchSemanticsNodes().isNotEmpty() }
                }
            }
            check(repo.state.value.resume == prev.resume && repo.state.value.resumeCard == prev.resumeCard)
            check(repo.state.value.lastPhotos==prev.lastPhotos && repo.state.value.shares==prev.shares)
            compose.runOnIdle { visible=false }
            compose.waitUntil(6000) { deleted.get() }
        } finally { repo.setPhotos(prev.photos) }
    }
}
