package net.yukh.twinbox.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Xml
import java.io.IOException
import java.io.StringReader
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.xmlpull.v1.XmlPullParser

data class DlnaServer(val name: String, val control: URI, val service: String, val base: URI)
data class DlnaEntry(val id: String, val title: String, val media: NetworkMedia? = null)
data class DlnaPage(val entries: List<DlnaEntry>, val nextIndex: Int?)

object DlnaClient {
    private const val SERVICE_PREFIX = "urn:schemas-upnp-org:service:ContentDirectory:"
    private const val MEDIA_SERVER = "urn:schemas-upnp-org:device:MediaServer:1"
    private const val MAX_SERVERS = 24
    private const val MAX_DESCRIPTION = 256 * 1024
    private const val MAX_RESPONSE = 2 * 1024 * 1024
    private const val PAGE_SIZE = 80

    suspend fun discover(context: Context): List<DlnaServer> = withContext(Dispatchers.IO) {
        val wifi = context.applicationContext.getSystemService(WifiManager::class.java)
        val lock = runCatching { wifi?.createMulticastLock("Twinbox DLNA")?.apply { acquire() } }.getOrNull()
        val locations = try {
            DatagramSocket().use { socket ->
                socket.soTimeout = 450
                val multicast = InetAddress.getByName("239.255.255.250")
                for (target in listOf(MEDIA_SERVER, SERVICE_PREFIX + "1")) {
                    val query = ("M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
                        "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: $target\r\n\r\n").toByteArray()
                    socket.send(DatagramPacket(query, query.size, multicast, 1900))
                }
                val results = linkedSetOf<String>()
                val deadline = SystemClock.elapsedRealtime() + 3_000
                val packet = DatagramPacket(ByteArray(8_192), 8_192)
                while (SystemClock.elapsedRealtime() < deadline && results.size < MAX_SERVERS) {
                    currentCoroutineContext().ensureActive()
                    packet.length = packet.data.size
                    try {
                        socket.receive(packet)
                    } catch (_: SocketTimeoutException) {
                        continue
                    }
                    val response = String(packet.data, packet.offset, packet.length, Charsets.ISO_8859_1)
                    response.lineSequence().firstOrNull { it.substringBefore(':').equals("location", true) }
                        ?.substringAfter(':')?.trim()?.let { results += it }
                }
                results
            }
        } finally {
            lock?.release()
        }
        val descriptions = Semaphore(4)
        locations.map { location ->
            async { descriptions.withPermit { runCatching { readServer(location) }.getOrNull() } }
        }.awaitAll().filterNotNull().distinctBy { it.control }.sortedBy { it.name.lowercase() }
    }

    suspend fun describe(location: String): DlnaServer = withContext(Dispatchers.IO) { readServer(location) }

    private fun readServer(location: String): DlnaServer {
        val url = httpUri(location) ?: throw IOException("Invalid media server address")
        var friendlyName = ""
        var base = url
        var contentDirectory: Pair<String, String>? = null
        val response = request(url, maxChars = MAX_DESCRIPTION)
        val parser = parser(response)
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType != XmlPullParser.START_TAG) continue
            when (parser.name) {
                "friendlyName" -> if (friendlyName.isBlank()) friendlyName = parser.nextText().trim()
                "URLBase" -> httpUri(parser.nextText())?.let { base = it }
                "service" -> {
                    var type = ""
                    var control = ""
                    parser.children {
                        when (name) {
                            "serviceType" -> type = nextText().trim()
                            "controlURL" -> control = nextText().trim()
                            else -> skip()
                        }
                    }
                    if (contentDirectory == null && type.startsWith(SERVICE_PREFIX) &&
                        (type.removePrefix(SERVICE_PREFIX).toIntOrNull() ?: 0) > 0 && control.isNotBlank()
                    ) {
                        contentDirectory = type to control
                    }
                }
            }
        }
        val (service, path) = contentDirectory ?: throw IOException("No ContentDirectory service")
        val control = httpUri(base.resolve(path).toString()) ?: throw IOException("Invalid control URL")
        return DlnaServer(friendlyName.ifBlank { url.host }, control, service, base)
    }

    suspend fun browse(server: DlnaServer, objectId: String, start: Int = 0): DlnaPage = withContext(Dispatchers.IO) {
        val xml = """<?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
              <s:Body><u:Browse xmlns:u="${server.service}">
                <ObjectID>${escape(objectId)}</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
                <Filter>*</Filter><StartingIndex>$start</StartingIndex><RequestedCount>$PAGE_SIZE</RequestedCount><SortCriteria></SortCriteria>
              </u:Browse></s:Body>
            </s:Envelope>""".trimIndent()
        val quote = '"'
        val soap = parser(request(server.control, xml, "$quote${server.service}#Browse$quote"))
        var result: String? = null
        var returned: Int? = null
        var total: Int? = null
        while (soap.next() != XmlPullParser.END_DOCUMENT) {
            if (soap.eventType != XmlPullParser.START_TAG) continue
            when (soap.name) {
                "Result" -> result = soap.nextText()
                "NumberReturned" -> returned = soap.nextText().trim().toIntOrNull()
                "TotalMatches" -> total = soap.nextText().trim().toIntOrNull()
            }
        }
        val didl = result ?: throw IOException("Missing Browse result")
        val entries = mutableListOf<DlnaEntry>()
        var count = 0
        if (didl.isNotBlank()) {
            parser(didl).children {
                when (name) {
                    "container", "item" -> {
                        count++
                        readEntry(server.base)?.let { entries += it }
                    }
                    else -> skip()
                }
            }
        }
        val advance = returned?.takeIf { it > 0 } ?: count
        val next = start.toLong() + advance
        val more = count > 0 && advance > 0 && next <= Int.MAX_VALUE &&
            (total?.takeIf { it > 0 }?.let { next < it } ?: (advance >= PAGE_SIZE))
        DlnaPage(entries, next.toInt().takeIf { more })
    }

    private fun XmlPullParser.readEntry(base: URI): DlnaEntry? {
        val folder = name == "container"
        val id = getAttributeValue(null, "id").orEmpty()
        var title = ""
        var type = ""
        val resources = mutableListOf<Pair<String, String>>()
        children {
            when (name) {
                "title" -> title = nextText()
                "class" -> type = nextText().trim()
                "res" -> {
                    val protocol = getAttributeValue(null, "protocolInfo").orEmpty()
                    resources += protocol to nextText().trim()
                }
                else -> skip()
            }
        }
        title = title.trim().ifBlank { id }
        if (id.isBlank()) return null
        if (folder) return DlnaEntry(id, title)
        if (type.startsWith("object.item.imageItem")) return null
        val mediaClass = type.startsWith("object.item.videoItem") || type.startsWith("object.item.audioItem")
        val playable = resources.firstNotNullOfOrNull { (info, value) ->
            val mime = info.split(':', limit = 4).getOrNull(2).orEmpty().trim().lowercase()
            val accepted = mime.startsWith("video/") || mime.startsWith("audio/") ||
                mime in NetworkMedia.hlsMimeTypes ||
                ((mime.isBlank() || mime == "*" || mime == "application/octet-stream") && mediaClass)
            if (value.isBlank() || !accepted) null
            else runCatching { base.resolve(value) }.getOrNull()
                ?.let { mediaUri(it.toString()) }
                ?.let { NetworkMedia(it.toString(), title, mime) }
        } ?: return null
        return DlnaEntry(id, title, playable)
    }

    private fun request(
        uri: URI,
        body: String? = null,
        soapAction: String? = null,
        maxChars: Int = MAX_RESPONSE,
    ): String {
        val connection = uri.toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 4_000
        connection.readTimeout = 6_000
        connection.useCaches = false
        try {
            if (body != null) {
                val bytes = body.toByteArray(Charsets.UTF_8)
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "text/xml; charset=utf-8")
                connection.setRequestProperty("SOAPAction", soapAction)
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.outputStream.use { it.write(bytes) }
            }
            if (connection.responseCode !in 200..299) throw IOException("DLNA request failed")
            return connection.inputStream.reader(Charsets.UTF_8).use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val read = reader.read(buffer)
                    if (read == -1) break
                    if (text.length + read > maxChars) throw IOException("DLNA response is too large")
                    text.append(buffer, 0, read)
                }
                text.toString()
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun httpUri(value: String) = mediaUri(value)?.takeIf { !it.scheme.equals("rtsp", true) }

    private fun parser(xml: String): XmlPullParser = Xml.newPullParser().apply {
        setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
        setInput(StringReader(xml))
        nextTag()
    }

    private inline fun XmlPullParser.children(visit: XmlPullParser.() -> Unit) {
        val parent = depth
        while (true) {
            when (next()) {
                XmlPullParser.START_TAG -> if (depth == parent + 1) visit()
                XmlPullParser.END_TAG -> if (depth == parent) return
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun XmlPullParser.skip() {
        val parent = depth
        while (true) {
            when (next()) {
                XmlPullParser.END_TAG -> if (depth == parent) return
                XmlPullParser.END_DOCUMENT -> return
            }
        }
    }

    private fun escape(value: String) = value.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
}
