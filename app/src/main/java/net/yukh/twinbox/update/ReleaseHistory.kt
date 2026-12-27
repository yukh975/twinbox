package net.yukh.twinbox.update

/** Select only the requested release. A delayed site rollout must never show notes for another version. */
internal fun releaseLines(page: String, version: String): List<String> {
    val entry = page.substringAfter("id=\"v$version\"", "").substringBefore("</article>").substringBefore("</details>")
    val body = entry.substringAfter("<div class=\"release-body\"", "").substringBefore("</div>")
    return Regex("<(h3|li)>(.*?)</\\1>", RegexOption.DOT_MATCHES_ALL).findAll(body)
        .map { it.groupValues[2] }.toList()
}
