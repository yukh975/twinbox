package net.yukh.twinbox.iptv

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.BufferedInputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream

/** Одна передача в программе. */
data class Program(val start: Long, val stop: Long, val title: String, val desc: String = "")

/** XMLTV-гид: id канала → передачи по возрастанию start. Ключи — в нижнем регистре. */
class Epg(
    val channels: Map<String, List<Program>>,
    val loadedAt: Long = System.currentTimeMillis(),
    private val offsetMs: Long = 0,
) {
    // Keep a single unshifted cache. Changing the offset does not reload XMLTV.
    fun shifted(minutes: Int) = Epg(channels, loadedAt, minutes * 60_000L)

    private fun Program.displayTime() = if (offsetMs == 0L) this
        else copy(start = start + offsetMs, stop = stop + offsetMs)

    private fun raw(key: String) = channels[key.lowercase().trim()].orEmpty()

    fun now(channelKeys: Collection<String>, at: Long = System.currentTimeMillis()): Program? =
        channelKeys.firstNotNullOfOrNull { key -> raw(key).firstOrNull { at - offsetMs in it.start until it.stop }?.displayTime() }

    fun programs(channelKey: String): List<Program> {
        val rows = raw(channelKey)
        if (offsetMs == 0L || rows.isEmpty()) return rows
        return object : AbstractList<Program>() {
            override val size get() = rows.size
            override fun get(index: Int) = rows[index].displayTime()
        }
    }

    /** Текущая передача и всё, что ещё не закончилось. Первый подходящий ключ канала. */
    fun lineup(channelKeys: Collection<String>, at: Long = System.currentTimeMillis()): List<Program> {
        val list = channelKeys.firstNotNullOfOrNull { key -> programs(key).takeIf { it.isNotEmpty() } }.orEmpty()
        return list.filter { it.stop > at }
    }

    companion object {
        val EMPTY = Epg(emptyMap())

        fun parseFeed(input: InputStream, keys: Set<String>): Epg =
            input.buffered(64 * 1024).use { buffered ->
                val xml = unzipped(buffered)
                if (xml === buffered) parse(xml, keys) else xml.use { parse(it, keys) }
            }

        // при ручном Accept-Encoding HttpURLConnection не распаковывает ответ сам
        private fun unzipped(input: BufferedInputStream): InputStream {
            input.mark(2)
            val gzip = input.read() == 0x1f && input.read() == 0x8b
            input.reset()
            return if (gzip) GZIPInputStream(input, 64 * 1024) else input
        }

        fun parse(text: String): Epg = parse(text.byteInputStream())

        fun parse(
            input: InputStream,
            keys: Set<String> = emptySet(),
            at: Long = System.currentTimeMillis(),
        ): Epg {
            val from = at - 3 * 3600_000L
            val until = at + 15 * 3600_000L
            val parser = Xml.newPullParser()
            parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
            parser.setInput(input, null)
            val channels = HashMap<String, MutableList<Program>>()
            // XMLTV часто пишет channel="123", а в плейлисте только имя. Имя берём из display-name.
            val accept = HashSet<String>()
            val aliases = HashMap<String, MutableList<String>>()
            var event = parser.eventType
            var id: String? = null
            var channelId: String? = null
            var start = 0L
            var stop = 0L
            var title = ""
            var desc = ""
            while (event != XmlPullParser.END_DOCUMENT) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "channel" -> channelId = parser.getAttributeValue(null, "id")?.lowercase()?.trim()
                        "display-name" -> {
                            val cid = channelId
                            if (cid != null && keys.isNotEmpty()) {
                                val name = parser.nextText().lowercase().trim()
                                if (cid in keys || name in keys) {
                                    accept += cid
                                    if (name in keys && name != cid && name !in aliases[cid].orEmpty()) {
                                        aliases.getOrPut(cid) { mutableListOf() }.add(name)
                                    }
                                }
                            }
                        }
                        "programme" -> {
                            val raw = parser.getAttributeValue(null, "channel")?.lowercase()?.trim()
                            id = raw?.takeIf { keys.isEmpty() || it in keys || it in accept }
                            if (id != null) {
                                start = parseTime(parser.getAttributeValue(null, "start")) ?: 0L
                                stop = parseTime(parser.getAttributeValue(null, "stop"))
                                    ?: (start + 30 * 60_000L)
                                if (stop <= from || start >= until) id = null
                            }
                            title = ""
                            desc = ""
                        }
                        "title" -> if (id != null) title = parser.nextText()
                        "desc" -> if (id != null) desc = parser.nextText().take(600)
                    }
                } else if (event == XmlPullParser.END_TAG) {
                    when (parser.name) {
                        "channel" -> channelId = null
                        "programme" -> {
                            id?.let { key ->
                                val program = Program(start, stop, title, desc)
                                channels.getOrPut(key) { mutableListOf() } += program
                                aliases[key].orEmpty().forEach { alias ->
                                    channels.getOrPut(alias) { mutableListOf() } += program
                                }
                            }
                            id = null
                        }
                    }
                }
                event = parser.next()
            }
            channels.values.forEach { it.sortBy { p -> p.start } }
            return Epg(channels)
        }

        private val formats = listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmmss", "yyyyMMddHHmm Z", "yyyyMMddHHmm")

        fun parseTime(s: String?): Long? {
            if (s == null) return null
            val trimmed = s.trim()
            for (f in formats) {
                val fmt = SimpleDateFormat(f, Locale.US)
                if (!f.endsWith("Z")) fmt.timeZone = TimeZone.getTimeZone("UTC")
                runCatching { return fmt.parse(trimmed)!!.time } // фиксированный колонтитул — без lenient-сюрпризов
            }
            return null
        }
    }
}

/** Короткая подпись времени для OSD: "20:00 — 21:30". */
fun Long.hhmm(): String = SimpleDateFormat("HH:mm", Locale.getDefault()).format(this)
