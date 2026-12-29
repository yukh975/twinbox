package net.yukh.twinbox

import java.net.URI
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import net.yukh.twinbox.google.*
import org.junit.Assert.*
import org.junit.Test

class PhotosPickerTest {
    private val id = "AAECAwQFBgcICQoLDA0ODxAREhMUFRYX"
    private val pair = """{"write":"$id","read":"${id.reversed()}"}"""
    private val grant = """{"access":"temporary","seconds":3600,"id":"abc","pollingConfig":{"pollInterval":"1.5s","timeoutIn":"20s"}}"""
    private val sample = """{"type":"PHOTO","mediaFile":{"baseUrl":"https://lh3.googleusercontent.com/abc","filename":"A.jpg"}}"""
    private fun seal(code: PairCode): ByteArray {
        val key = Base64.getUrlDecoder().decode(code.link.substringAfterLast('.'))
        val iv = ByteArray(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key,"AES"), GCMParameterSpec(128,iv))
        cipher.updateAAD(id.toByteArray())
        return iv + cipher.doFinal(grant.toByteArray())
    }

    @Test fun oneDeviceOnly() {
        val code = PairCode(id)
        assertEquals("00001",code.digits)
        val msg = seal(code)
        assertEquals("abc",code.open(msg)["id"]!!.jsonPrimitive.content)
        assertTrue(runCatching { PairCode(id).open(msg) }.isFailure)
        msg[18]++
        assertTrue(runCatching { code.open(msg) }.isFailure)
    }
    @Test fun trustedMediaOnly() {
        for (url in listOf("http://lh3.googleusercontent.com/abc","https://lh3.googleusercontent.com.evil.invalid/a",
            "https://bad@lh3.googleusercontent.com/path","https://localhost/a","https://lh3.googleusercontent.com:1234/a"))
            assertFalse(googleMedia(URI(url)))
        val processing = Json.parseToJsonElement("""{"type":"VIDEO","mediaFile":{"baseUrl":"https://lh3.googleusercontent.com/123","mediaFileMetadata":{"videoMetadata":{"processingStatus":"PROCESSING"}}}}""")
        assertFalse(pickedFile(processing.jsonObject, mutableSetOf())!!.ready)
    }
    @Test fun pollingPagingAndCleanup() = runBlocking {
        lateinit var message: ByteArray
        val waits = mutableListOf<Long>()
        var deleted = 0
        var polls = 0
        val picker = PhotosPicker(transport = { url,auth,method ->
            if (url.startsWith(PAIR_SITE)) {
                check(auth != "temporary")
                if (url.endsWith("/pair")) pair.toByteArray()
                else {
                    check(auth == id.reversed())
                    message
                }
            } else {
                check(auth == "temporary")
                when {
                    method == "DELETE" -> { deleted++; "" }
                    url.endsWith("sessions/abc") -> if (++polls == 1) """{"pollingConfig":{"pollInterval":"2s","timeoutIn":"10s"}}""" else """{"mediaItemsSet":true}"""
                    url.contains("pageToken=x%2By") -> """{"mediaItems":[$sample]}"""
                    else -> """{"mediaItems":[$sample],"nextPageToken":"x+y"}"""
                }.toByteArray()
            }
        },wait = { waits.add(it) })
        val files = picker.select { if (it != null) message = seal(it) }
        assertEquals(listOf(2000L,1500L,2000L),waits)
        assertEquals(listOf("A.jpg","A (2).jpg"),files.map { it.name })
        picker.close()
        assertEquals(1,deleted)
        assertTrue(runCatching { picker.photo(files.first(), 300) }.exceptionOrNull() is Expired)
    }
    @Test fun cancelWaitingPair() {
        var dropped = false
        val picker = PhotosPicker(transport = { url,auth,method ->
            if (method == "DELETE") dropped = url.endsWith("/take") && auth == id.reversed()
            pair.toByteArray()
        }, wait = { throw kotlinx.coroutines.CancellationException() })
        runBlocking { runCatching { picker.select {} } }
        picker.close()
        assertTrue(dropped)
    }

    @Test fun streamAndGrantAreClosedTogether() = runBlocking {
        var time = 10L
        var dropped = 0
        var disconnected = false
        lateinit var message: ByteArray
        val picker = PhotosPicker(transport = { url, _, method ->
            when {
                method == "DELETE" -> { dropped++; byteArrayOf() }
                url.endsWith("/pair") -> pair.toByteArray()
                url.endsWith("/take") -> message
                url.endsWith("/sessions/abc") -> """{"mediaItemsSet":true}""".toByteArray()
                else -> """{"mediaItems":[$sample]}""".toByteArray()
            }
        }, connect = { url, _, auth, range ->
            check(auth == "temporary" && range == "bytes=7-")
            object : java.net.HttpURLConnection(java.net.URL(url)) {
                override fun disconnect() { disconnected = true }
                override fun usingProxy() = false
                override fun connect() {}
                override fun getResponseCode() = 206
                override fun getHeaderField(name: String) = "bytes 7-8/9"
                override fun getInputStream(): java.io.InputStream = byteArrayOf(7, 8).inputStream()
            }
        }, wait = {}, now = { time })
        val item = picker.select { if (it != null) message = seal(it) }.single()
        val open = picker.video(item, 7)
        assertEquals(7, open.read())
        time += 3600000
        picker.checkExpiry()
        picker.awaitExpiry()
        assertTrue(runCatching { picker.video(item, 7) }.exceptionOrNull() is Expired)
        picker.close()
        picker.close()
        assertTrue(disconnected)
        assertEquals(1, dropped)
    }
}
