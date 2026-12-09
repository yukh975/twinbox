package net.yukh.twinbox.iptv

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.yukh.twinbox.data.Playlist
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/**
 * Загрузка плейлиста по ссылке — тот же формат, что у OTT Navigator:
 * обычная http(s)-ссылка на M3U, в т.ч. «провайдерские» ссылки вида
 * `http://host:8080/get.php?username=..&password=..&type=m3u_plus`.
 */
class PlaylistLoader(private val context: Context) {

    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val listSerializer =
        kotlinx.serialization.builtins.ListSerializer(TvChannel.serializer())

    private fun cacheFile(id: String) = File(context.filesDir, "playlist-$id.json")
    private fun lastEpgFile() = File(context.filesDir, "last-epg-url.txt")

    fun clearForRestore() {
        context.filesDir.listFiles()?.filter { it.name.startsWith("playlist-") && it.name.endsWith(".json") }
            ?.forEach { it.delete() }
        lastEpgFile().delete()
        lastGuideFile().delete()
    }

    suspend fun fetch(playlist: Playlist): ParseResult = withContext(Dispatchers.IO) {
        val text = httpGet(playlist.url).trimStart('\uFEFF', ' ', '\n', '\r', '\t')
        // Ссылка может оказаться адресом Xtream-портала (JSON) — тогда другой путь.
        val result = if (text.startsWith("{")) {
            loadXtream(playlist.id, text) ?: throw IllegalStateException(appText(R.string.the_server_response_is_not_an))
        } else {
            M3u.parse(text, playlist.id)
        }
        if (result.channels.isEmpty()) throw IllegalStateException(appText(R.string.the_playlist_contains_no_channels))
        val fromHeader = M3u.guideList(result.epgUrl, playlist.url) + M3u.guideList(result.localGuide, playlist.url)
        val links = fromHeader.ifEmpty {
            M3u.xmltvFromPlaylist(playlist.url).takeIf { it.isNotBlank() }?.let(::listOf).orEmpty()
        }.distinct()
        val guide = links.joinToString("|")
        if (guide.isNotBlank()) lastEpgFile().writeText(guide)
        scheduleReload(guide)
        result.copy(epgUrl = guide)
    }

    suspend fun saveCached(id: String, channels: List<TvChannel>) = withContext(Dispatchers.IO) {
        cacheFile(id).writeText(json.encodeToString(listSerializer, channels))
    }

    suspend fun cachedChannels(id: String): List<TvChannel> = withContext(Dispatchers.IO) {
        runCatching {
            json.decodeFromString(listSerializer, cacheFile(id).readText())
        }.getOrDefault(emptyList())
    }

    suspend fun lastEpgUrl(): String = withContext(Dispatchers.IO) {
        runCatching { lastEpgFile().takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
    }

    /** x-tvg-loc: локальный гид от провайдера (у Xtream — ключ "xmltv"). */
    suspend fun saveLastGuide(url: String) = withContext(Dispatchers.IO) {
        runCatching { lastGuideFile().writeText(url) }
    }

    suspend fun lastGuideUrl(): String = withContext(Dispatchers.IO) {
        runCatching { lastGuideFile().takeIf { it.exists() }?.readText().orEmpty() }.getOrDefault("")
    }

    private fun lastGuideFile() = File(context.filesDir, "last-local-guide.txt")

    /**
     * Ссылки на плейлист/гид у провайдера (hls.gd, tv.team и подобные)
     * персональные и протухают. Раз в 6 часов перезагружаем плейлист в фоне —
     * иначе к следующему вечеру «ничего не работает» у всех, кроме тех, кто
     * зашёл в настройки. Требует разрешения REQUEST_IGNORE_BATTERY_OPTIMIZATIONS
     * или хотя бы AlarmManager.setAndAllowWhileIdle.
     */
    private fun scheduleReload(epgUrl: String) {
        runCatching {
            val am = context.getSystemService(android.app.AlarmManager::class.java)
            val pi = android.app.PendingIntent.getBroadcast(
                context, 0,
                android.content.Intent(context, net.yukh.twinbox.RefreshReceiver::class.java),
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
            )
            am.setAndAllowWhileIdle(
                android.app.AlarmManager.ELAPSED_REALTIME,
                android.os.SystemClock.elapsedRealtime() + 6 * 3600_000L,
                pi,
            )
        }
    }

    // --- Xtream: get.php?username=u&password=p&type=m3u_plus обычно уже M3U,
    // но если ссылка на player_api.php — собираем каналы из JSON. ---
    private fun loadXtream(id: String, firstBody: String): ParseResult? = runCatching {
        val obj = json.decodeFromString<XtreamResponse>(firstBody)
        val base = URL(obj.serverInfo?.url ?: return null)
        val root = "${base.protocol}://${base.host}:${base.port.let { if (it > 0) it else base.defaultPort }}"
        val creds = base.query?.split('&')?.associate { it.substringBefore('=') to it.substringAfter('=') }.orEmpty()
        val user = creds["username"] ?: return null
        val pass = creds["password"] ?: return null
        val list = json.decodeFromString<List<XtreamChannel>>(
            httpGet("$root/player_api.php?username=$user&password=$pass&action=get_live_streams")
        )
        val channels = list.map {
            TvChannel(
                id = "$id-${it.streamId}",
                name = it.name,
                url = "$root/live/$user/$pass/${it.streamId}.ts",
                group = it.categoryName?.ifBlank { "Без группы" } ?: "Без группы",
                logo = it.streamIcon.orEmpty(),
                epgIds = listOfNotNull(it.epgChannelId, it.name).filter(String::isNotBlank),
                number = it.num,
                playlistId = id,
            )
        }
        ParseResult(channels, "", isXtream = true)
    }.getOrNull()

    /** Разбирает XMLTV из сетевого потока с настройками соединения провайдера. */
    fun fetchEpg(url: String, keys: Set<String>): Epg {
        val conn = open(url).apply {
            useCaches = false
            setRequestProperty("Accept-Encoding", "gzip")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return Epg.parseFeed(conn.inputStream, keys)
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 20_000
        conn.readTimeout = 120_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", UA)
        if (conn is HttpsURLConnection) {
            // домашние/провайдерские хосты часто на самоподписанных сертификатах
            runCatching {
                conn.sslSocketFactory = insecureSsl().socketFactory
                conn.hostnameVerifier = javax.net.ssl.HostnameVerifier { _, _ -> true }
            }
        }
        return conn
    }

    private fun httpGet(url: String): String {
        val conn = open(url)
        // свой Accept-Encoding отключает автораспаковку HttpURLConnection
        conn.setRequestProperty("Accept-Encoding", "gzip")
        return try {
            val code = conn.responseCode
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            val raw = conn.inputStream
            val stream = if (conn.contentEncoding?.contains("gzip", true) == true) GZIPInputStream(raw) else raw
            stream.use { it.readBytes().toString(Charsets.UTF_8) }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        /** Часть хостингов отдаёт контент только «своему» UA. */
        const val UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

        private fun insecureSsl(): SSLContext {
            val tm = arrayOf<TrustManager>(object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun checkServerTrusted(chain: Array<X509Certificate>, authType: String) = Unit
                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            })
            return SSLContext.getInstance("TLS").apply { init(null, tm, SecureRandom()) }
        }
    }
}

@kotlinx.serialization.Serializable
private data class XtreamResponse(val serverInfo: XtreamInfo? = null)

@kotlinx.serialization.Serializable
private data class XtreamInfo(val url: String? = null)

@kotlinx.serialization.Serializable
private data class XtreamChannel(
    val num: Int? = null,
    val name: String = "",
    @kotlinx.serialization.SerialName("stream_id") val streamId: Int = 0,
    @kotlinx.serialization.SerialName("stream_icon") val streamIcon: String? = null,
    @kotlinx.serialization.SerialName("epg_channel_id") val epgChannelId: String? = null,
    @kotlinx.serialization.SerialName("category_name") val categoryName: String? = null,
)
