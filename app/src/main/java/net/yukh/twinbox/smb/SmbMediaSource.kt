package net.yukh.twinbox.smb

import android.media.MediaDataSource
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.isActive

/** Keep the container header across seeks to the index at EOF and back to the video track. */
internal class SmbMediaSource(
    private val length: Long,
    private val job: CoroutineContext,
    private val fetch: (Long, ByteArray, Int) -> Int,
) : MediaDataSource() {
    private class Block {
        val data = ByteArray(64 * 1024)
        var start = 0L
        var size = 0
        operator fun contains(pos: Long) = pos >= start && pos < start + size
    }

    private val header = Block()
    private val current = Block()
    private var remaining = 4 * 1024 * 1024
    override fun getSize() = length

    @Synchronized
    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (size == 0) return 0
        if (!job.isActive || position !in 0 until length) return -1
        val block = if (position in header || position == 0L) header else current
        if (position !in block) {
            if (remaining <= 0) return -1
            val bytes = minOf(block.data.size.toLong(), remaining.toLong(), length - position).toInt()
            block.size = 0
            val count = fetch(position, block.data, bytes)
            if (count <= 0) return -1
            block.start = position
            block.size = count
            remaining -= count
        }
        val start = (position - block.start).toInt()
        val count = minOf(size, block.size - start)
        block.data.copyInto(buffer, offset, start, start + count)
        return count
    }

    // withMediaSource owns the handle, which may also be needed by the track extractor.
    override fun close() = Unit
}
