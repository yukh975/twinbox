package net.yukh.twinbox.smb

import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.SocketTimeoutException
import jcifs.smb.NtStatus
import jcifs.smb.SmbAuthException
import jcifs.smb.SmbException
import kotlinx.coroutines.delay

internal fun IOException.recoverable(): Boolean = !isMissingDirectory() &&
    generateSequence<Throwable>(this) { it.cause }.take(8).none {
        it is SmbAuthException || (it is InterruptedIOException && it !is SocketTimeoutException) ||
            it is SmbException && it.ntStatus in setOf(NtStatus.NT_STATUS_ACCESS_DENIED,
                NtStatus.NT_STATUS_LOGON_FAILURE, NtStatus.NT_STATUS_BAD_NETWORK_NAME)
    }

internal suspend fun <T> readFolder(remote: Boolean, list: suspend () -> T): T {
    var attempts = 0
    while (true) {
        try { return list() } catch (e: IOException) {
            if (!remote || !e.recoverable() || attempts == 2) throw e
            delay(750L shl attempts++)
        }
    }
}

// Only retry reads, never replay an SMB write. The HTTP bridge can close a stream during a seek.
internal class ReconnectingStream(
    private var position: Long,
    private val wait: (Long) -> Unit = Thread::sleep,
    private val open: (Long) -> InputStream,
) : InputStream() {
    @Volatile private var closed = false
    @Volatile private var input: InputStream? = null
    private val single = ByteArray(1)
    override fun read(): Int = if (read(single, 0, 1) < 0) -1 else single[0].toInt() and 255

    override fun read(buffer: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        var attempts = 0
        while (true) {
            if (closed || Thread.currentThread().isInterrupted) throw InterruptedIOException()
            try {
                val active = input ?: open(position).also {
                    input = it
                    if (closed) { it.close(); throw InterruptedIOException() }
                }
                val n = active.read(buffer, off, len)
                if (n > 0) position += n
                return n
            } catch (failure: IOException) {
                runCatching { input?.close() }
                input = null
                if (closed || !failure.recoverable() || attempts == 2) throw failure
                try { wait(500L shl attempts++) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    throw InterruptedIOException()
                }
            }
        }
    }

    override fun available() = input?.available() ?: 0
    override fun close() { closed = true; input?.close(); input = null }
}
