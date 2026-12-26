package net.yukh.twinbox.net

import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal val legacyVideoExtensions = setOf("avi", "wmv", "asf", "mpg", "mpeg", "rm", "rmvb", "ram")
internal val legacyAudioExtensions = setOf("ra", "wma")

internal fun legacyFormat(path: String?, network: NetworkMedia?): String? {
    if (network?.url?.startsWith("rtsp:", ignoreCase = true) == true) return null
    val name = path ?: network?.url?.substringBefore('?')?.substringBefore('#').orEmpty()
    val ext = name.substringAfterLast('/', name).substringAfterLast('.', "").lowercase()
    if (ext in legacyVideoExtensions || ext in legacyAudioExtensions) return ext
    return when (network?.mimeType?.substringBefore(';')?.lowercase()?.trim()) {
        "video/x-msvideo", "video/avi" -> "avi"
        "video/x-ms-wmv", "video/x-ms-asf" -> "wmv"
        "video/mpeg" -> "mpg"
        "audio/x-ms-wma" -> "wma"
        "application/vnd.rn-realmedia", "application/vnd.rn-realmedia-vbr" -> "rm"
        "audio/x-pn-realaudio" -> "ram"
        else -> null
    }
}

// RAM is normally a small text pointer. Some collections use .ram for the actual media.
private const val MAX_POINTER = 16 * 1024

internal fun readRam(input: InputStream): String? {
    val bytes = ByteArray(MAX_POINTER + 1)
    var size = 0
    while (size < bytes.size) {
        val n = input.read(bytes, size, bytes.size - size)
        if (n < 0) break
        size += n
        if (size >= 4 && (bytes.decodeToString(0, 4) == ".RMF" || (bytes.decodeToString(0, 3) == ".ra" && bytes[3] == 0xfd.toByte()))) return null
    }
    require(size <= MAX_POINTER)
    return bytes.decodeToString(0, size).removePrefix("\uFEFF").lineSequence()
        .map { it.trim() }.first { it.isNotBlank() && !it.startsWith('#') }
        .also { require(it.none(Char::isISOControl) && !it.equals("--stop--", true)) }
}

// Never forward SMB credentials to a server named by a pointer.
internal fun ramTarget(entry: String, path: String?, url: String, smbUrl: (String) -> String): String {
    if (mediaUri(entry) != null) return entry
    val relative = entry.replace('\\', '/')
    require(!relative.startsWith("//") && ':' !in relative.substringBefore('/'))
    if (path == null) {
        val resolved = URI(url).resolve(relative.replace(" ", "%20")).toASCIIString()
        require(mediaUri(resolved) != null && resolved != url)
        return resolved
    }
    val parts = if (relative.startsWith('/')) mutableListOf() else
        path.substringBeforeLast('/', "").split('/').filter(String::isNotEmpty).toMutableList()
    for (part in relative.split('/')) {
        when (part) {
            "", "." -> Unit
            ".." -> { require(parts.isNotEmpty()); parts.removeAt(parts.lastIndex) }
            else -> parts.add(part)
        }
    }
    val target = parts.joinToString("/")
    require(target.isNotEmpty() && target.substringAfterLast('.', "").lowercase() != "ram")
    return smbUrl(target)
}

internal suspend fun resolveRam(path: String?, url: String, smbUrl: (String) -> String): String =
    withContext(Dispatchers.IO) {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 8_000
            connection.readTimeout = 8_000
            connection.setRequestProperty("Range", "bytes=0-$MAX_POINTER")
            val entry = connection.inputStream.use(::readRam)
            if (entry == null) url else ramTarget(entry, path, connection.url.toString(), smbUrl)
        } finally {
            connection.disconnect()
        }
    }
