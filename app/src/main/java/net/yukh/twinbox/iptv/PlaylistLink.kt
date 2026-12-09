package net.yukh.twinbox.iptv

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import java.net.URI
import java.net.URLDecoder

/**
 * Распознавание «ссылки на плейлист» из текста: буфер обмена, QR-код,
 * QR-сканер с телефона (браузерная страница), ссылка из другого приложения.
 *
 * Понимает: M3U-ссылку, провайдерскую get.php?username=…&type=m3u_plus,
 * Xtream-портал и т.п. Если на странице нет прямой ссылки — берём сам URL,
 * дальше PlaylistLoader сам решит, что это (M3U или ответ Xtream).
 */
object PlaylistLink {

    /** Первая http(s)-ссылка, похожая на плейлист/портал, либо null. */
    fun find(text: String): String? {
        val candidates = Regex("""https?://[^\s"'<>()\[\]]+""", RegexOption.IGNORE_CASE)
            .findAll(text)
            .map { it.value.trimEnd('.', ',', ';', ')') }
            .toList()
        if (candidates.isEmpty()) return null
        // приоритет: m3u/get.php/player_api → прочие ссылки с username= → первая вообще
        return candidates.firstOrNull { isPlaylistLike(it) }
            ?: candidates.firstOrNull { it.contains("username=", true) }
            ?: candidates.first()
    }

    fun isPlaylistLike(url: String): Boolean {
        val u = runCatching { URI(url) }.getOrNull() ?: return false
        val path = u.path.orEmpty().lowercase()
        val query = u.query.orEmpty().lowercase()
        return path.endsWith(".m3u") || path.endsWith(".m3u8") ||
            path.contains("get.php") || path.contains("player_api.php") ||
            query.contains("type=m3u") || query.contains("m3u_plus") ||
            query.contains("username=") ||
            url.contains("tv.team", true)
    }

    /**
     * Страница QR-сканера с телефона (data: URL, отсканировали QR — открывается
     * на ТВ). Текст страницы несёт ссылку на плейлист — её разбираем здесь.
     * Если в странице ссылки нет — возвращаем null, и пользователь вводит её сам.
     */
    fun fromLandingUrl(landing: String): String? {
        val decoded = runCatching { URLDecoder.decode(landing, "UTF-8") }.getOrDefault(landing)
        return find(decoded)
    }

    /** Имя плейлиста по умолчанию: домен или хвост ссылки. */
    fun defaultName(url: String): String {
        val host = runCatching { URI(url).host }.getOrNull().orEmpty()
        return host.ifBlank { appText(R.string.playlist) }
    }
}
