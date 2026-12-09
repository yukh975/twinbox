package net.yukh.twinbox.net

import java.net.URI

data class NetworkMedia(val url: String, val title: String, val mimeType: String? = null) {
    companion object {
        val hlsMimeTypes = setOf("application/x-mpegurl", "application/vnd.apple.mpegurl", "audio/mpegurl")
    }
}

fun mediaUri(value: String): URI? {
    val uri = runCatching { URI(value.trim()) }.getOrNull() ?: return null
    return uri.takeIf {
        it.scheme?.lowercase() in setOf("http", "https", "rtsp") &&
            !it.host.isNullOrBlank() && (it.port == -1 || it.port in 1..65535)
    }
}
