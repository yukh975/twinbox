package net.yukh.twinbox.net

import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

class SmbProxy {
    private class Source(name: String, length: () -> Long, val open: (Long) -> InputStream) {
        val ext = name.substringAfterLast('.', "").lowercase().filter { it in 'a'..'z' || it in '0'..'9' }
        val total: Long? by lazy { runCatching(length).getOrNull() }
    }

    private val sources = ConcurrentHashMap<String, Source>()
    private var server: ServerSocket? = null
    private var port = 0
    private val pool = Executors.newFixedThreadPool(4)

    val baseUrl: String get() = "http://127.0.0.1:$port"

    // По расширению в URL ExoPlayer сразу берёт нужный экстрактор, а не перебирает все по очереди
    // (AVI в общем порядке почти последний, а AVI со звуком MP3 может уйти в Mp3Extractor).
    fun urlFor(name: String, length: () -> Long, open: (Long) -> InputStream): String {
        ensureStarted()
        val token = java.util.UUID.randomUUID().toString().replace("-", "")
        val src = Source(name, length, open)
        sources[token] = src
        return "$baseUrl/f/$token" + if (src.ext.isEmpty()) "" else ".${src.ext}"
    }

    fun clear() = sources.clear()
    fun remove(segment: String) { sources.remove(segment.substringBefore('.')) }

    @Synchronized
    private fun ensureStarted() {
        if (server != null) return
        val ss = ServerSocket(0, 50, java.net.InetAddress.getByName("127.0.0.1"))
        port = ss.localPort
        server = ss
        Thread({
            while (!ss.isClosed) {
                val socket = runCatching { ss.accept() }.getOrNull() ?: break
                pool.execute { handle(socket) }
            }
        }, "smb-proxy").apply { isDaemon = true; start() }
    }

    private fun handle(socket: Socket) = socket.use { s ->
        try {
            val input = s.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val requestLine = input.readLine() ?: return
            val headers = generateSequence { input.readLine() }.takeWhile { it.isNotEmpty() }
                .associate { line ->
                    val i = line.indexOf(':')
                    line.substring(0, i).trim().lowercase() to line.substring(i + 1).trim()
                }
            val parts = requestLine.split(' ').filter(String::isNotEmpty)
            if (parts.size < 2) return@use
            val token = parts[1].substringBefore('?').removePrefix("/f/").substringBefore('.')
            val src = sources[token]
            val total = src?.total
            val out = s.getOutputStream()
            if (src == null || total == null) {
                out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray(Charsets.ISO_8859_1))
                return@use
            }
            // Some cloud content providers return UNKNOWN_LENGTH. A full 200 response
            // delimited by connection close lets the player read forward without a disk copy.
            if (total < 0) {
                val head = "HTTP/1.1 200 OK\r\nContent-Type: ${mimeFor(src.ext)}\r\n" +
                    "Accept-Ranges: none\r\nConnection: close\r\n\r\n"
                if (parts[0] == "HEAD") out.write(head.toByteArray(Charsets.ISO_8859_1))
                else src.open(0).use { stream ->
                    out.write(head.toByteArray(Charsets.ISO_8859_1))
                    stream.copyTo(out, 64 * 1024)
                }
                return@use
            }
            val range = headers["range"]?.let { parseRange(it, total) }
            val start = range?.first ?: 0L
            val end = range?.second ?: (total - 1)
            val length = (end - start + 1).coerceAtLeast(0)
            val head = buildString {
                append(if (range != null) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
                append("Content-Type: ").append(mimeFor(src.ext)).append("\r\n")
                append("Accept-Ranges: bytes\r\n")
                append("Content-Length: ").append(length).append("\r\n")
                if (range != null) {
                    append(if (length > 0) "Content-Range: bytes $start-$end/$total\r\n" else "Content-Range: bytes */$total\r\n")
                }
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(Charsets.ISO_8859_1))
            if (parts[0] == "HEAD" || length == 0L) return@use
            src.open(start).use { body ->
                // jcifs дробит чтение по ~63 КБ и добирает хвост отдельным запросом к серверу:
                // крупные куски — меньше обращений, а первый мелкий — заголовок приходит сразу.
                val buf = ByteArray(512 * 1024)
                var step = 64 * 1024
                var left = length
                while (left > 0) {
                    val n = body.read(buf, 0, minOf(step.toLong(), left).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    left -= n
                    step = minOf(step * 2, buf.size)
                }
                out.flush()
            }
        } catch (_: Exception) {
            // клиент закрыл соединение при seek — это норма
        }
    }

    private fun parseRange(header: String, total: Long): Pair<Long, Long>? {
        val spec = header.removePrefix("bytes=").substringBefore(',').trim()
        if (!spec.contains('-')) return null
        val from = spec.substringBefore('-').toLongOrNull()
        val to = spec.substringAfter('-').toLongOrNull()
        return when {
            from == null && to == null -> null
            from == null -> (total - to!!).coerceAtLeast(0) to (total - 1)
            else -> from to (to ?: (total - 1)).coerceAtMost(total - 1)
        }
    }

    private fun mimeFor(ext: String): String = when (ext) {
        "mp4", "m4v" -> "video/mp4"
        "mkv" -> "video/x-matroska"
        "webm" -> "video/webm"
        "avi" -> "video/x-msvideo"
        "wmv" -> "video/x-ms-wmv"
        "asf" -> "video/x-ms-asf"
        "wma" -> "audio/x-ms-wma"
        "rm", "rmvb" -> "application/vnd.rn-realmedia"
        "ram", "ra" -> "audio/x-pn-realaudio"
        "mov" -> "video/quicktime"
        "ts", "m2ts" -> "video/mp2t"
        "mpg", "mpeg" -> "video/mpeg"
        "flv" -> "video/x-flv"
        "mp3" -> "audio/mpeg"
        "flac" -> "audio/flac"
        "aac" -> "audio/aac"
        "ogg", "opus" -> "audio/ogg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        else -> "application/octet-stream"
    }
}
