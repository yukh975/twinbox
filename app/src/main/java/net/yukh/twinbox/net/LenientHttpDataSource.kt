package net.yukh.twinbox.net

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.BaseDataSource
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * HTTP-источник данных для SMB-моста: сервер не знает полной длины файла,
 * поэтому допускаем ответы 200/206 без Content-Range и не требуем точного
 * совпадения Content-Length — читаем столько, сколько соответствует запрошенному
 * диапазону (или до конца потока).
 */
class LenientHttpDataSource(private val userAgent: String) : BaseDataSource(true) {

    private companion object {
        const val DEFAULT_LENGTH = -1L
    }

    private var connection: HttpURLConnection? = null
    private var stream: InputStream? = null
    private var uri: Uri? = null
    private var bytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        close()
        transferInitializing(dataSpec)
        val url = URL(dataSpec.uri.toString())
        val conn = url.openConnection() as HttpURLConnection
        conn.connectTimeout = 15_000
        conn.readTimeout = 30_000
        conn.setRequestProperty("User-Agent", userAgent)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Encoding", "identity")
        if (dataSpec.position != 0L || dataSpec.length != DEFAULT_LENGTH) {
            val end = if (dataSpec.length != DEFAULT_LENGTH) dataSpec.position + dataSpec.length - 1 else ""
            conn.setRequestProperty("Range", "bytes=${dataSpec.position}-$end")
        }
        connection = conn
        uri = dataSpec.uri
        stream = try {
            conn.inputStream
        } catch (e: IOException) {
            conn.disconnect()
            connection = null
            transferEnded()
            throw e
        }
        val code = conn.responseCode
        if (code != 200 && code != 206) {
            conn.disconnect()
            throw IOException("HTTP $code")
        }
        val contentLength = conn.contentLengthLong
        val length = when {
            dataSpec.length != DEFAULT_LENGTH -> dataSpec.length
            contentLength > 0 -> contentLength
            else -> Long.MAX_VALUE
        }
        bytesRemaining = length
        opened = true
        transferStarted(dataSpec)
        return if (length == Long.MAX_VALUE) dataSpec.length else length
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return -1
        val want = if (bytesRemaining == Long.MAX_VALUE) length else minOf(bytesRemaining, length.toLong()).toInt()
        val n = stream?.read(buffer, offset, want) ?: return -1
        if (n != -1) {
            bytesRemaining -= n
            bytesTransferred(n)
        }
        return n
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        stream?.let { runCatching { it.close() } }
        stream = null
        connection?.disconnect()
        connection = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    class Factory(private val userAgent: String) : DataSource.Factory {
        override fun createDataSource(): DataSource = LenientHttpDataSource(userAgent)
    }
}
