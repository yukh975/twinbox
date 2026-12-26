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
    @Test fun pairAndView() {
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
        val size = 8000 * 20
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
                else -> """{"mediaItems":[{"type":"PHOTO","mediaFile":{"filename":"camera.jpg","baseUrl":"https://lh3.googleusercontent.com/fake"}},{"type":"VIDEO","mediaFile":{"filename":"clip.mp4","baseUrl":"https://lh3.googleusercontent.com/film"}}]}""".toByteArray()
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
            object: HttpURLConnection(URL(url)) {
                override fun disconnect() {}
                override fun usingProxy() = false
                override fun connect() {}
                override fun getResponseCode() = 200
                override fun getContentLengthLong() = bytes.size.toLong()
                override fun getInputStream() = bytes.inputStream()
            }
        },wait={delay(100)})
        var visible by mutableStateOf(true)
        try {
            repo.setPhotos(prev.photos.copy(filename=true))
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
            compose.onNodeWithText("clip.mp4").performClick()
            compose.waitUntil(12000) { played.get() }
            check(repo.state.value.lastPhotos==prev.lastPhotos && repo.state.value.shares==prev.shares)
            compose.runOnIdle { visible=false }
            compose.waitUntil(6000) { deleted.get() }
        } finally { repo.setPhotos(prev.photos) }
    }
}
