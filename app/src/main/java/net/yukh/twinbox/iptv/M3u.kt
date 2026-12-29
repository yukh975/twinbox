package net.yukh.twinbox.iptv

import kotlinx.serialization.Serializable

/** Канал из M3U-плейлиста. */
@Serializable
data class TvChannel(
    val id: String,
    val name: String,
    val url: String,
    val group: String = "Без группы",
    val logo: String = "",
    /** tvg-id / tvg-name — ключи для EPG */
    val epgIds: List<String> = emptyList(),
    val number: Int? = null,
    val catchupUrl: String = "",
    val playlistId: String = "",
    val backupUrl: String = "",
)

private val adultGroup = Regex("18\\+|взросл|xxx|adult", RegexOption.IGNORE_CASE)

// Provider order changes at refresh. The positional playback id is not a visibility key.
internal val TvChannel.visibilityKey: String
    get() = listOf(playlistId, group, epgIds.firstOrNull().orEmpty(), name).joinToString("\u001f")

internal fun String.isAdultGroup() = adultGroup.containsMatchIn(this)

internal fun TvChannel.isAdult() = group.isAdultGroup()

internal fun List<TvChannel>.visibleChannels(hideAdultCategories: Boolean): List<TvChannel> =
    if (hideAdultCategories) filterNot { it.isAdult() } else this

internal fun List<TvChannel>.previousPlayable(current: TvChannel, history: List<String>): TvChannel? {
    if (current.isAdult()) return null
    return history.asSequence().filter { it != current.name }
        .mapNotNull { name -> firstOrNull { it.name == name && !it.isAdult() } }
        .firstOrNull()
}

internal fun List<TvChannel>.lastPlayable(name: String, id: String?): TvChannel? {
    val matches = filter { it.name == name && !it.isAdult() }
    return matches.firstOrNull { it.id == id } ?: matches.singleOrNull()
}

data class ParseResult(
    val channels: List<TvChannel>,
    /** x-tvg-url / url-tvg — удалённый XMLTV */
    val epgUrl: String,
    /** x-tvg-loc — локальный XMLTV (ключ "xmltv" в Xtream-плейлистах) */
    val localGuide: String = "",
    val isXtream: Boolean = false,
)

object M3u {
    private val attrRegex = Regex("""([A-Za-z0-9_.\-]+)=(?:"([^"]*)"|'([^']*)')""")

    /**
     * Разбор M3U/M3U8. Понимает #EXTINF с атрибутами (tvg-id, tvg-name, tvg-logo,
     * group-title, catchup-source), #EXTGRP, #EXTM3U x-tvg-url / url-tvg.
     */
    fun parse(text: String, playlistId: String): ParseResult {
        val channels = mutableListOf<TvChannel>()
        var epgUrl = ""
        var groupFromTag = ""
        var localGuide = ""
        var defaultArchive = ""
        var pending: String? = null
        var idx = 0

        fun handleLine(raw: String) {
            val line = raw.trim('\uFEFF', ' ', '\t', '\r')
            when {
                line.startsWith("#EXTM3U") -> {
                    val attrs = attributes(line)
                    defaultArchive = attrs["catchup-source"].orEmpty()
                    epgUrl = epgUrl.ifBlank {
                        attrs["x-tvg-url"] ?: attrs["url-tvg"] ?: attrs["tvg-url"] ?: ""
                    }
                    groupFromTag = ""
                    localGuide = attrs["x-tvg-loc"] ?: attrs["x-tvg-loc-url"] ?: localGuide
                }
                line.startsWith("#EXTINF") -> {
                    val attrs = attributes(line)
                    // 0: tvg-name, 1: tvg-id, 2: logo, 3: group, 4: chno, 5: catchup, 6: title, 7: backup
                    pending = listOf(
                        attrs["tvg-name"].orEmpty(),
                        attrs["tvg-id"].orEmpty(),
                        attrs["tvg-logo"].orEmpty(),
                        attrs["group-title"].orEmpty(),
                        attrs["tvg-chno"].orEmpty(),
                        attrs["catchup-source"] ?: defaultArchive,
                        extinfTitle(line),
                        (attrs["backup-url"] ?: attrs["tvg-backup"]).orEmpty(),
                    ).joinToString("\u0001")
                }
                line.startsWith("#EXTGRP:") -> groupFromTag = line.substringAfter(':').trim()
                line.startsWith("#") -> Unit // прочие директивы (#KODIPROP, #EXTVLCOPT) пропускаем
                line.isNotEmpty() -> {
                    val url = line
                    val p = pending
                    idx++
                    if (p == null) {
                        channels += TvChannel(
                            id = "$playlistId-$idx", name = url.substringAfterLast('/'), url = url,
                            playlistId = playlistId,
                        )
                    } else {
                        val parts = p.split('\u0001')
                        val name = parts.getOrNull(0).orEmpty().ifBlank { parts.getOrNull(6).orEmpty() }
                        val group = parts.getOrNull(3).orEmpty().ifBlank { groupFromTag }.ifBlank { "Без группы" }
                        channels += TvChannel(
                            id = "$playlistId-$idx",
                            name = name.ifBlank { url.substringAfterLast('/') },
                            url = url,
                            group = group,
                            logo = parts.getOrNull(2).orEmpty(),
                            epgIds = listOf(parts.getOrNull(1).orEmpty(), parts.getOrNull(0).orEmpty())
                                .map(String::trim).filter(String::isNotEmpty).distinct(),
                            number = parts.getOrNull(4)?.toIntOrNull(),
                            catchupUrl = parts.getOrNull(5).orEmpty(),
                            backupUrl = parts.getOrNull(7)?.takeIf {
                                it.startsWith("https://", true) || it.startsWith("http://", true)
                            }.orEmpty(),
                            playlistId = playlistId,
                        )
                        pending = null
                    }
                }
            }
        }

        text.lineSequence().forEach(::handleLine)
        return ParseResult(channels, epgUrl, localGuide, isXtream = false)
    }

    /**
     * Сортировка групп в порядке плейлиста: провайдеры нумеруют группы
     * («1. News/Новости»), алфавит по названию всё смешает.
     */
    fun sortedGroups(channels: List<TvChannel>): List<String> {
        val first = LinkedHashMap<String, Int>()
        channels.forEachIndexed { i, ch -> first.putIfAbsent(ch.group, i) }
        return first.keys.sortedWith(
            compareBy({ groupNumber(it) }, { first[it] ?: Int.MAX_VALUE }, { it.lowercase() }),
        )
    }

    /** «1. News/Новости» → 1; без номера — в конец (Int.MAX_VALUE). */
    fun groupNumber(group: String): Int {
        val m = Regex("^\\s*(\\d{1,3})\\s*[.):]").find(group) ?: return Int.MAX_VALUE
        return m.groupValues[1].toIntOrNull() ?: Int.MAX_VALUE
    }

    /** Склейка нескольких плейлистов: одинаковый URL+имя оставляем один раз. */
    fun dedupe(list: List<TvChannel>): List<TvChannel> =
        list.distinctBy { it.url.trim().lowercase() }

    /** EPG-ключи канала: tvg-id, tvg-name, затем само имя — гиды у провайдеров не строгие. */
    fun epgKeys(ch: TvChannel): List<String> =
        (ch.epgIds + ch.name).map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

    /**
     * Ссылки программы из заголовка плейлиста. Провайдеры пишут несколько адресов
     * через запятую прямо в x-tvg-url. Относительный адрес считается от ссылки плейлиста.
     */
    fun guideList(raw: String, playlistUrl: String): List<String> =
        raw.split('|', ',', '\n', '\r', '\t')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { absoluteGuide(it, playlistUrl) }
            .filter { it.startsWith("http://") || it.startsWith("https://") }
            .distinct()

    /** У Xtream программа — xmltv.php с тем же логином, что у get.php, даже если в шапке нет url-tvg. */
    fun xmltvFromPlaylist(playlistUrl: String): String {
        val url = runCatching { java.net.URL(playlistUrl) }.getOrNull() ?: return ""
        val params = url.query.orEmpty().split('&').mapNotNull { part ->
            val key = part.substringBefore('=').lowercase()
            val value = part.substringAfter('=', "")
            if (key.isBlank() || value.isBlank()) null else key to value
        }.toMap()
        val user = params["username"] ?: return ""
        val pass = params["password"] ?: return ""
        val port = if (url.port > 0) ":${url.port}" else ""
        return "${url.protocol}://${url.host}$port/xmltv.php?username=$user&password=$pass"
    }

    private fun absoluteGuide(raw: String, playlistUrl: String): String {
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        val base = runCatching { java.net.URL(playlistUrl) }.getOrNull() ?: return ""
        val withScheme = if (raw.startsWith("//")) "${base.protocol}:$raw" else raw
        return runCatching { java.net.URL(base, withScheme).toString() }.getOrDefault("")
    }

    /** Имя канала — после запятой вне кавычек. Запятая внутри tvg-name не обрезает атрибуты. */
    private fun extinfTitle(line: String): String {
        var quoted = false
        for (i in line.indices) {
            when (line[i]) {
                '"' -> quoted = !quoted
                ',' -> if (!quoted) return line.substring(i + 1).trim()
            }
        }
        return ""
    }

    private fun attributes(line: String): Map<String, String> =
        attrRegex.findAll(line).associate { match ->
            val value = match.groupValues[2].ifEmpty { match.groupValues[3] }
            match.groupValues[1].lowercase() to value
        }
}

internal fun TvChannel.archive(program: Program?, now: Long): String? {
    if (program == null || program.stop > now || program.stop <= program.start || catchupUrl.isBlank()) return null
    val start = program.start / 1000
    val end = program.stop / 1000
    var path = catchupUrl
    for ((name, value) in mapOf("utc" to start, "start" to start, "utcend" to end, "end" to end,
        "duration" to end - start, "offset" to now / 1000 - start, "lutc" to now / 1000, "now" to now / 1000)) {
        path = path.replace("$" + "{$name}", value.toString()).replace("{$name}", value.toString())
    }
    return runCatching {
        val uri = java.net.URI(url)
        val target = when {
            path.startsWith("&") -> url + path
            path.startsWith("?") -> url.substringBefore('?') + path
            else -> uri.resolve(path).toString()
        }
        target.takeIf { it != url && java.net.URI(it).scheme?.lowercase() in setOf("http", "https") }
    }.getOrNull()
}
