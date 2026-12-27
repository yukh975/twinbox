package net.yukh.twinbox.google

import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.*
import net.yukh.twinbox.data.photoDate
import net.yukh.twinbox.data.uniqueName

internal const val PAIR_SITE = "https://twinbox.yukh.net/photos/"
private const val API = "https://photospicker.googleapis.com/v1/"
private val json = Json { ignoreUnknownKeys = true }
private fun String.encoded() = URLEncoder.encode(this, "UTF-8").replace("+", "%20")
private fun JsonObject.string(name: String) = (get(name) as? JsonPrimitive)?.contentOrNull.orEmpty()
private fun String.secondsMs() = removeSuffix("s").toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 }?.let { (it * 1000).toLong() }
internal class Expired : IOException()
internal class PickerError(val status: Int) : IOException()

internal class PairCode(private val write: String) {
    private val key = ByteArray(32).also { SecureRandom().nextBytes(it) }
    val link get() = PAIR_SITE + "#" + write + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(key)
    val digits: String
    init {
        require(write.matches(Regex("[A-Za-z0-9_-]{32}")))
        val bytes = Base64.getUrlDecoder().decode(write)
        digits = ((bytes[0].toInt() and 255) * 256 + (bytes[1].toInt() and 255)).toString().padStart(5, '0')
    }

    fun open(body: ByteArray): JsonObject {
        require(body.size in 29..16384)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, body, 0, 12))
        cipher.updateAAD(write.toByteArray())
        val bytes = cipher.doFinal(body, 12, body.size - 12)
        return try { json.parseToJsonElement(bytes.decodeToString()).jsonObject } finally { bytes.fill(0) }
    }
    fun clear() = key.fill(0)
}

internal class PickedFile(
    val name: String, val url: String, val video: Boolean, val created: Long, val ready: Boolean,
    val width: Int? = null, val height: Int? = null, val camera: String? = null,
) {
    val taken get() = photoDate(created)
}

internal fun googleMedia(uri: URI): Boolean {
    val host = uri.host?.lowercase() ?: return false
    return uri.scheme == "https" && uri.port in listOf(-1, 443) && uri.userInfo == null &&
        host.endsWith(".googleusercontent.com") && uri.fragment == null
}

internal fun pickedFile(row: JsonObject, names: MutableSet<String>): PickedFile? {
    val video = when (row.string("type")) {
        "VIDEO" -> true
        "PHOTO" -> false
        else -> return null
    }
    val media = row["mediaFile"]?.jsonObject ?: return null
    val uri = media.string("baseUrl")
    if (!runCatching { googleMedia(URI(uri)) }.getOrDefault(false)) return null
    val label = media.string("filename").replace(Regex("[\\p{Cntrl}]"), "_").trim().take(220)
    val name = uniqueName(label.ifBlank { if (video) "video.mp4" else "photo.jpg" }, names)
    val metadata = media["mediaFileMetadata"] as? JsonObject
    val status = (metadata?.get("videoMetadata") as? JsonObject)?.string("processingStatus")
    fun dimension(field: String) = metadata?.string(field)?.toIntOrNull()?.takeIf { it > 0 }
    val camera = metadata?.string("cameraModel")?.trim()?.take(120)?.ifEmpty { null }
    val date = runCatching { Instant.parse(row.string("createTime")).toEpochMilli() }.getOrDefault(0L)
    return PickedFile(name, uri, video, date, !video || status.isNullOrEmpty() || status == "READY",
        dimension("width"), dimension("height"), camera)
}

private fun request(url: String, method: String, bearer: String?, range: String? = null): HttpURLConnection {
    val conn = URI(url).toURL().openConnection() as HttpURLConnection
    conn.apply {
        useCaches = false
        instanceFollowRedirects = false
        connectTimeout = 10000
        readTimeout = if (range == null) 15000 else 30000
        requestMethod = method
        if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
        if (range != null) {
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Range", range)
        }
    }
    return conn
}

private fun fetch(url: String, token: String? = null, method: String = "GET"): ByteArray {
    val conn = request(url, method, token)
    try {
        val status = conn.responseCode
        if (status == 204) return byteArrayOf()
        if (status !in 200..299) throw PickerError(status)
        return conn.inputStream.use { stream ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            while (true) {
                val n = stream.read(buf)
                if (n < 0) break
                require(out.size() + n <= 1024 * 1024)
                out.write(buf, 0, n)
            }
            out.toByteArray()
        }
    } finally { conn.disconnect() }
}

internal class PhotosPicker(
    private val transport: (String, String?, String) -> ByteArray = ::fetch,
    private val connect: (String, String, String?, String?) -> HttpURLConnection = ::request,
    private val wait: suspend (Long) -> Unit = { delay(it) },
    private val now: () -> Long = { System.nanoTime() / 1_000_000L },
) {
    private var read = ""
    private var session = ""
    @Volatile private var token = ""
    @Volatile private var expiry = 0L
    private var key: PairCode? = null
    private val streams = mutableSetOf<InputStream>()
    private val revoked = MutableStateFlow(false)
    val remaining get() = if (revoked.value) 0L else (expiry - now()).coerceAtLeast(0)

    // A coroutine delay can be suspended while the TV sleeps. Recheck on wake too.
    fun checkExpiry() { if (remaining == 0L) revoked.value = true }

    suspend fun awaitExpiry() {
        withTimeoutOrNull(remaining) { revoked.first { it } }
    }
    private fun get(url: String, auth: String? = token, method: String = "GET") =
        json.parseToJsonElement(transport(url, auth, method).decodeToString()).jsonObject

    suspend fun select(display: suspend (PairCode?) -> Unit): List<PickedFile> {
        val start = now()
        val handshake = get(PAIR_SITE + "pair", null, "POST")
        read = handshake.string("read").also { require(it.matches(Regex("[A-Za-z0-9_-]{32}"))) }
        val code = PairCode(handshake.string("write"))
        key = code
        display(code)
        val data = try {
            var reply = byteArrayOf()
            while (reply.isEmpty()) {
                wait(2000)
                if (now() - start > 300000) throw Expired()
                reply = transport(PAIR_SITE + "take", read, "GET")
            }
            read = ""
            code.open(reply)
        } finally { code.clear() }
        display(null)
        session = data.string("id").also { require(it.isNotBlank() && it != "." && it != "..") }
        token = data.string("access").also { require(it.isNotEmpty() && it.all { c -> c.code in 33..126 }) }
        val ttl = data.string("seconds").toLong().coerceIn(1L, 3600L)
        expiry = start + ttl * 1000L - 15000L
        var state = data
        var until = expiry
        while (true) {
            val expires = state.string("expireTime")
            if (expires.isNotEmpty()) {
                expiry = minOf(expiry, now() + (Instant.parse(expires).toEpochMilli() - System.currentTimeMillis()))
            }
            if (remaining == 0L) throw Expired()
            if (state.string("mediaItemsSet") == "true") break
            val config = state["pollingConfig"]?.jsonObject
            val interval = config?.string("pollInterval")?.secondsMs()?.coerceAtLeast(1000L) ?: 5000L
            config?.string("timeoutIn")?.secondsMs()?.let { until = minOf(until, now() + it) }
            val left = minOf(until - now(), remaining)
            if (left <= 0) throw Expired()
            wait(minOf(left, interval))
            if (now() >= until || remaining == 0L) throw Expired()
            state = get(API + "sessions/" + session.encoded())
        }
        val names = mutableSetOf<String>()
        val items = mutableListOf<PickedFile>()
        val pages = mutableSetOf<String>()
        var page = ""
        do {
            currentCoroutineContext().ensureActive()
            if (remaining == 0L) throw Expired()
            require(pages.add(page) && pages.size <= 2000)
            val next = if (page.isBlank()) "" else "&pageToken=" + page.encoded()
            val result = get(API + "mediaItems?sessionId=" + session.encoded() + "&pageSize=100" + next)
            result["mediaItems"]?.jsonArray?.forEach { row ->
                pickedFile(row.jsonObject, names)?.let { items.add(it) }
            }
            require(items.size <= 2000)
            page = result.string("nextPageToken")
        } while (page.isNotEmpty())
        if (remaining == 0L) throw Expired()
        return items
    }

    // Only the initial, trusted Google Photos host receives the temporary OAuth grant.
    private fun media(url: String, range: String? = null): HttpURLConnection {
        val auth = token
        if (remaining == 0L || auth.isEmpty()) throw Expired()
        var uri = URI(url)
        require(googleMedia(uri))
        repeat(4) {
            if (remaining == 0L || token.isEmpty()) throw Expired()
            val conn = connect(uri.toASCIIString(), "GET", if (it == 0) auth else null, range)
            var accepted = false
            try {
                val status = conn.responseCode
                if (status == 200 || status == 206) {
                    accepted = true
                    return conn
                }
                if (it == 0 && status == 401) revoked.value = true
                if (status !in setOf(301,302,303,307,308)) throw PickerError(status)
                uri = uri.resolve(conn.getHeaderField("Location"))
                require(googleMedia(uri) || (uri.scheme == "https" && uri.userInfo == null &&
                    uri.port in listOf(-1,443) && uri.host?.endsWith(".googlevideo.com") == true))
            } finally { if (!accepted) conn.disconnect() }
        }
        throw IOException()
    }

    fun videoLength(item: PickedFile): Long {
        val conn = media(item.url + "=dv", "bytes=0-0")
        return try {
            if (conn.responseCode == 206) conn.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
            else conn.contentLengthLong
        } finally { conn.disconnect() }
    }

    fun photo(item: PickedFile, side: Int) = open(media(item.url + "=w$side-h$side"), 0)
    fun video(item: PickedFile, offset: Long) = open(media(item.url + "=dv", "bytes=$offset-"), offset)

    private fun open(conn: HttpURLConnection, offset: Long): InputStream {
        try {
            if (offset > 0 && (conn.responseCode != 206 ||
                    conn.getHeaderField("Content-Range")?.startsWith("bytes $offset-") != true)) throw IOException()
            val stream = object : FilterInputStream(conn.inputStream) {
                override fun close() {
                    synchronized(streams) { streams.remove(this) }
                    try { super.close() } finally { conn.disconnect() }
                }
            }
            synchronized(streams) {
                if (remaining == 0L || token.isEmpty()) { stream.close(); throw Expired() }
                streams.add(stream)
            }
            return stream
        } catch (e: Exception) { conn.disconnect(); throw e }
    }

    fun close() {
        val auth = token
        token = ""
        expiry = 0L
        revoked.value = true
        key?.clear()
        key = null
        val pending = read
        read = ""
        synchronized(streams) { streams.toList() }.forEach { runCatching { it.close() } }
        if (pending.isNotEmpty()) runCatching { transport(PAIR_SITE + "take", pending, "DELETE") }
        if (auth.isNotEmpty()) runCatching { transport(API + "sessions/" + session.encoded(), auth, "DELETE") }
    }
}
