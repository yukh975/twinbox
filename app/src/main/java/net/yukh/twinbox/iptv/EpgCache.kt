package net.yukh.twinbox.iptv

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/** Один заменяемый снимок отфильтрованных передач. Ссылки и исходный XML не сохраняются. */
class EpgCache(dir: File) {
    private val file = File(dir, "guide-v1.gz")

    val bytes get() = file.length()
    fun expire(cutoff: Long) {
        if (file.lastModified() < cutoff || file.length() > MAX_BYTES) file.delete()
    }

    fun clear() { check(!file.exists() || file.delete()) }

    fun key(sources: List<String>, playlists: List<String>): String {
        val bytes = (sources + "" + playlists).joinToString("\u0000").toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }

    fun read(key: String): Epg? {
        if (file.length() !in 1L..MAX_BYTES) return null
        return try {
            DataInputStream(GZIPInputStream(file.inputStream().buffered()).buffered()).use { input ->
                if (input.readUTF() != key) return null
                val time = input.readLong()
                val now = System.currentTimeMillis()
                if (now - time !in 0L..12 * 3600_000L) return null
                val channels = HashMap<String, List<Program>>()
                var remaining = MAX_PROGRAMS
                repeat(input.readInt().also { require(it in 1..MAX_PROGRAMS) }) {
                    val id = input.readUTF()
                    val count = input.readInt()
                    require(count in 0..remaining)
                    remaining -= count
                    val rows = ArrayList<Program>()
                    repeat(count) {
                        val p = Program(input.readLong(), input.readLong(), input.readUTF(), input.readUTF())
                        if (p.stop > now - 3 * 3600_000L) rows.add(p)
                    }
                    if (rows.isNotEmpty()) channels[id] = rows
                }
                require(input.read() == -1)
                if (channels.isEmpty()) null else Epg(channels, time)
            }
        } catch (_: Exception) {
            file.delete()
            null
        }
    }

    fun save(key: String, epg: Epg) {
        if (epg.channels.values.sumOf { it.size.toLong() } > MAX_PROGRAMS) return
        try {
            file.outputStream().use { raw ->
                DataOutputStream(GZIPOutputStream(raw).buffered()).use { out ->
                    out.writeUTF(key)
                    out.writeLong(epg.loadedAt)
                    out.writeInt(epg.channels.size)
                    for ((id, rows) in epg.channels) {
                        out.writeUTF(id)
                        out.writeInt(rows.size)
                        for (p in rows) {
                            out.writeLong(p.start)
                            out.writeLong(p.stop)
                            out.writeUTF(p.title.take(1024))
                            out.writeUTF(p.desc.take(600))
                            if (raw.channel.position() > MAX_BYTES) throw IOException("EPG cache limit")
                        }
                    }
                }
            }
            if (file.length() > MAX_BYTES) file.delete()
        } catch (_: IOException) {
            file.delete()
        }
    }

    private companion object {
        const val MAX_BYTES = 8L * 1024 * 1024
        const val MAX_PROGRAMS = 150_000
    }
}
