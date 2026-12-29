package net.yukh.twinbox.net

import com.jcraft.jsch.ChannelSftp
import com.jcraft.jsch.HostKeyRepository
import com.jcraft.jsch.JSch
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.smb.SmbItem
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.xmlpull.v1.XmlPullParser
import java.io.*
import java.net.URI
import java.security.MessageDigest
import java.util.Base64

/** Additional sources support listing, playback and byte-range reads only. */
internal class RemoteFolder(private val share: Share) {
    private val root = URI(share.host)
    private val protocol = root.scheme.lowercase()
    private val port = root.port
    private val base = root.path.orEmpty().trimEnd('/')
    private val address = requireNotNull(root.host)

    init {
        require(protocol in listOf("https", "http", "ftp", "sftp"))
        require(root.userInfo == null && root.query == null && root.fragment == null)
        require(port == -1 || port in 1..65535)
        require(listOf(base, share.user, share.password).none { value -> value.any { it.isISOControl() } })
        require(base.split('/').none { it == ".." || it == "." })
    }

    private fun safe(name: String) = name.isNotBlank() && name !in listOf(".", "..") &&
        name.none { it.isISOControl() || it in "/\\|" }

    private fun full(path: String): String {
        require(path.isEmpty() || path.split('/').all(::safe))
        return "$base/$path"
    }

    fun list(path: String): List<SmbItem> {
        val folder = full(path)
        val result = mutableListOf<SmbItem>()
        fun add(name: String, dir: Boolean, size: Long, modified: Long) {
            if (!safe(name)) return
            result.add(SmbItem(name, if (path.isEmpty()) name else "$path/$name", dir, size, modified))
        }
        when (protocol) {
            "ftp" -> {
                val client = ftp()
                try {
                    if (!client.changeWorkingDirectory(folder)) throw IOException()
                    val files = if (client.hasFeature("MLST")) client.mlistDir() else client.listFiles()
                    for (file in files) if (file.isFile || file.isDirectory)
                        add(file.name, file.isDirectory, file.size, file.timestamp?.timeInMillis ?: 0L)
                } finally { client.disconnect() }
            }
            "sftp" -> {
                val channel = sftp()
                try {
                    for (entry in channel.ls(escape(folder))) {
                        val info = entry.attrs
                        if (!info.isLink) add(entry.filename, info.isDir, info.size, info.mTime * 1000L)
                    }
                } finally { channel.session.disconnect() }
            }
            else -> davList(path, ::add)
        }
        return result.distinctBy { it.path }.sortedWith(compareByDescending<SmbItem> { it.isDir }
            .thenBy { net.yukh.twinbox.smb.SmbClient.naturalKey(it.name) })
    }

    fun length(path: String): Long {
        full(path)
        return list(path.substringBeforeLast('/', "")).firstOrNull { it.path == path }?.size
            ?: throw FileNotFoundException()
    }

    fun stream(path: String, offset: Long): InputStream {
        val file = full(path)
        require(offset >= 0)
        return when (protocol) {
            "ftp" -> {
                val client = ftp()
                owned({ client.disconnect() }) {
                    client.restartOffset = offset
                    client.retrieveFileStream(file) ?: throw FileNotFoundException()
                }
            }
            "sftp" -> {
                val channel = sftp()
                owned({ channel.session.disconnect() }) { channel.get(escape(file), null, offset) }
            }
            else -> {
                val req = request(path)
                if (offset > 0) req.header("Range", "bytes=$offset-")
                val response = http.newCall(req.build()).execute()
                owned(response::close) {
                    if (!response.isSuccessful || offset > 0 && (response.code != 206 ||
                        response.header("Content-Range")?.startsWith("bytes $offset-") != true)) throw IOException()
                    requireNotNull(response.body).byteStream()
                }
            }
        }
    }

    private fun owned(closeOwner: () -> Unit, open: () -> InputStream): InputStream {
        val stream = try { open() } catch (e: Exception) {
            runCatching { closeOwner() }
            throw IOException(e)
        }
        return object : FilterInputStream(stream) {
            private var closed = false
            @Synchronized override fun close() {
                if (closed) return
                closed = true
                try { super.close() } finally { closeOwner() }
            }
        }
    }

    private fun ftp(): FTPClient {
        val client = FTPClient()
        try {
            client.connectTimeout = 9000
            client.defaultTimeout = 12000
            client.setDataTimeout(java.time.Duration.ofSeconds(15))
            client.controlEncoding = "UTF-8"
            client.connect(address, if (port == -1) 21 else port)
            if (!client.login(share.user.ifBlank { "anonymous" }, share.password)) throw IOException("Login failed")
            client.enterLocalPassiveMode()
            if (!client.setFileType(FTP.BINARY_FILE_TYPE)) throw IOException()
            return client
        } catch (e: Exception) {
            runCatching { client.disconnect() }
            throw e
        }
    }

    private fun escape(value: String) = value.replace("*", "\\*").replace("?", "\\?")

    private fun sftp(): ChannelSftp {
        val jsch = JSch()
        val pinned = share.domain.trim().removeSuffix("=")
        var actual: String? = null
        val keys = jsch.hostKeyRepository
        jsch.setHostKeyRepository(object : HostKeyRepository by keys {
            override fun check(host: String, key: ByteArray): Int {
                actual = "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(
                    MessageDigest.getInstance("SHA-256").digest(key))
                return if (actual == pinned) HostKeyRepository.OK else HostKeyRepository.CHANGED
            }
        })
        val session = jsch.getSession(share.user, address, if (port == -1) 22 else port)
        try {
            session.setConfig("StrictHostKeyChecking", "yes")
            session.setConfig("PreferredAuthentications", "password")
            session.setPassword(share.password.toByteArray(Charsets.UTF_8))
            session.timeout = 15000
            session.connect(9000)
            return (session.openChannel("sftp") as ChannelSftp).apply { connect(9000) }
        } catch (e: Exception) {
            session.disconnect()
            if (actual != null && actual != pinned) throw FingerprintRequired(actual.orEmpty())
            throw IOException(e)
        }
    }

    private fun request(path: String): Request.Builder {
        val url = share.host.toHttpUrl().newBuilder().encodedPath(URI(null, null, full(path), null).rawPath).build()
        return Request.Builder().url(url).header("Accept-Encoding", "identity").apply {
            if (share.user.isNotEmpty()) header("Authorization", Credentials.basic(share.user, share.password, Charsets.UTF_8))
        }
    }

    private fun davList(path: String, add: (String, Boolean, Long, Long) -> Unit) {
        val request = request(path).header("Depth", "1").method("PROPFIND",
            """<propfind xmlns="DAV:"><prop><resourcetype/><getcontentlength/><getlastmodified/></prop></propfind>"""
                .toRequestBody("application/xml; charset=utf-8".toMediaType())).build()
        val directory = request.url.newBuilder().apply {
            if (!request.url.encodedPath.endsWith('/')) addPathSegment("")
        }.build()
        http.newCall(request.newBuilder().url(directory).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("WebDAV HTTP " + response.code)
            val parser = android.util.Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_DOCDECL, false)
            parser.setInput(requireNotNull(response.body).byteStream(), null)
            var name = ""
            var dir = false
            var size = 0L
            var modified = 0L
            val dates = java.text.SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss z", java.util.Locale.US)
            while (parser.next() != XmlPullParser.END_DOCUMENT) {
                if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                    "response" -> { name = ""; dir = false; size = 0; modified = 0 }
                    "href" -> {
                        val link = directory.resolve(parser.nextText().trim()) ?: continue
                        val segments = link.pathSegments.dropLastWhile { it.isEmpty() }
                        if (segments.dropLast(1) == directory.pathSegments.dropLast(1))
                            name = segments.lastOrNull().orEmpty()
                    }
                    "collection" -> dir = true
                    "getcontentlength" -> size = parser.nextText().trim().toLongOrNull() ?: 0
                    "getlastmodified" -> {
                        val value = parser.nextText()
                        modified = runCatching { dates.parse(value)?.time }.getOrNull() ?: 0
                    }
                } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "response")
                    add(name, dir, size, modified)
            }
        }
    }

    companion object {
        private val http by lazy { OkHttpClient.Builder().followRedirects(false).followSslRedirects(false).build() }
    }
}

internal class FingerprintRequired(val fingerprint: String) : IOException()
