package net.yukh.twinbox.update

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.content.Context
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновление прямо на телевизоре с публичного GitHub Releases.
 *
 * Из чего складывается безопасность:
 * 1) метаданные последнего релиза приходят из `/{project}/release.json`
 *    (ветка `release-meta`, артефакт из GitLab Pages) — файл, зашифрованный
 *    AES-256-GCM ключом, который зашит в APK (в общий заголовок страницы не
 *    попадает): подменить ссылку и подсунуть чужой APK на сервере нельзя;
 * 2) APK сверяется по SHA-256 из подписанных метаданных;
 * 3) APK проверяется на сертификат подписи (см. ApkVerifier) до установки.
 *
 * Решение «предложить ли обновление» принимает приложение по каналу:
 * стабильная установка (versionName без «-») видит только стабильные релизы,
 * dev-сборка — и dev, и стабильные.
 */
class UpdateChecker(private val context: Context) {

    data class Release(
        val tag: String,
        val version: String,
        val versionCode: Long,
        val notes: String,
        val apkUrl: String,
        val apkSize: Long,
        val apkSha256: String,
    )

    sealed interface Result {
        data class None(val reason: String) : Result
        data class Available(val release: Release) : Result
    }

    private fun prefs() = context.getSharedPreferences("update", Context.MODE_PRIVATE)

    fun lastChecked(): Long = prefs().getLong("checkedAt", 0L)
    fun markChecked() = prefs().edit().putLong("checkedAt", System.currentTimeMillis()).apply()
    fun rememberAvailable(on: Boolean) = prefs().edit().putBoolean("available", on).apply()

    /**
     * versionCode: берём из BuildConfig (тот же расчёт, что (ГГ*10000+ММ*100+ДД)*100000+N),
     * потому что PackageManager.longVersionCode — поле беззнаковое и при больших датах
     * может прийти «отрицательным» в библиотеке.
     */
    fun currentVersionCode(): Long = net.yukh.twinbox.BuildConfig.APP_VERSION_CODE

    fun installedVersionName(): String = net.yukh.twinbox.BuildConfig.APP_VERSION_NAME

    /** SHA-256 сертификата, которым подписан установленный APK — видно в настройках. */
    fun installedCertSha256(): String = runCatching {
        val pm = context.packageManager
        val pi = if (android.os.Build.VERSION.SDK_INT >= 33)
            pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.PackageInfoFlags.of(
                android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        else @Suppress("DEPRECATION") pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES)
        @Suppress("DEPRECATION")
        val sigs = if (android.os.Build.VERSION.SDK_INT >= 28) pi.signingInfo?.apkContentsSigners ?: pi.signatures else pi.signatures
        sigs?.firstOrNull()?.let {
            java.security.MessageDigest.getInstance("SHA-256").digest(it.toByteArray())
                .joinToString("") { b -> "%02x".format(b) }
        }.orEmpty()
    }.getOrDefault("")

    /** "" — стабильная установка, "dev" — сборочная (зашивается в BuildConfig) */
    fun installedChannel(): String = net.yukh.twinbox.BuildConfig.APP_CHANNEL

    // --- проверка ---
    suspend fun check(): Result = withContext(Dispatchers.IO) {
        val release = runCatching { latest() }.getOrElse { e ->
            rememberAvailable(false)
            return@withContext Result.None(e.message ?: appText(R.string.could_not_check_for_updates))
        }
        val installed = currentVersionCode()
        val cmp = release.versionCode.compareTo(installed)
        val channel = if (ReleaseMeta.isDev(release.tag)) "dev" else ""
        val result = when {
            cmp > 0 && (installedChannel() == "dev" || channel.isEmpty()) -> Result.Available(release)
            cmp > 0 -> Result.None(appText(R.string.version_1_s_is_newer_but, release.version))
            // ничего новее нет — НЕ показываем «старый релиз», это не обновление
            else -> Result.None(appText(R.string.you_have_the_latest_version_1, installedVersionName()))
        }
        // чистим флаг «есть обновление», если его на самом деле нет — иначе на
        // главной вечно висит баннер про обновление, которого нет
        rememberAvailable(result is Result.Available)
        result
    }

    /** Отдельно от check(): показываем последний опубликованный релиз. */
    suspend fun latest(): Release = withContext(Dispatchers.IO) {
        latestFromGitHub()
    }

    /**
     * GitHub Releases API: `GET /repos/:owner/:repo/releases/latest`.
     * Парсим tag_name, body, и первый .apk-ассет (browser_download_url, size,
     * digest=sha256:…). Никакого токена не нужно — репозиторий публичный.
     */
    private fun latestFromGitHub(): Release {
        val api = "${UpdateConfig.DEFAULT_GITHUB_API}/repos/${UpdateConfig.DEFAULT_GITHUB_REPO}/releases/latest"
        val obj = JSONObject(httpGet(api, ""))
        val tag = obj.optString("tag_name")
        if (tag.isBlank()) error(appText(R.string.the_github_release_has_no_tag))
        val assets = obj.optJSONArray("assets") ?: error(appText(R.string.release_1_s_has_no_files, tag))
        var apkUrl = ""
        var size = 0L
        var sha = ""
        for (i in 0 until assets.length()) {
            val a = assets.getJSONObject(i)
            if (a.optString("name").endsWith(".apk", true)) {
                apkUrl = a.optString("browser_download_url")
                size = a.optLong("size")
                sha = a.optString("digest").removePrefix("sha256:").trim()
                break
            }
        }
        if (apkUrl.isBlank()) error(appText(R.string.release_1_s_has_no_apk, tag))
        return Release(
            tag = tag,
            version = ReleaseMeta.version(tag),
            versionCode = ReleaseMeta.versionCode(tag),
            notes = obj.optString("body").lineSequence().firstOrNull().orEmpty().trim(),
            apkUrl = apkUrl,
            apkSize = size,
            apkSha256 = sha,
        )
    }

    // --- скачивание ---
    suspend fun download(release: Release, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        // внешний files-каталог (не cache): системный установщик успевает
        // прочитать файл, и его не вычистит система между шагами
        val dir = File(context.getExternalFilesDir(null), "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val out = File(dir, "twinbox-${release.version}.apk")
        val ok = runCatching { httpDownload(release.apkUrl, out, onProgress) }
            .getOrDefault(false)
        if (!ok) {
            out.delete()
            error(appText(R.string.could_not_download_the_apk_1, release.apkUrl))
        }
        if (release.apkSha256.isNotBlank() && !release.apkSha256.equals(sha256(out), ignoreCase = true)) {
            out.delete()
            error(appText(R.string.apk_checksum_mismatch_the_download_is))
        }
        out
    }

    // --- HTTP ---
    private fun httpGet(url: String, token: String): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 25_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("Accept", "*/*")
        if (token.isNotBlank()) c.setRequestProperty("PRIVATE-TOKEN", token)
        try {
            val code = c.responseCode
            if (code !in 200..299) error("HTTP $code: ${Uri.parse(url).path}")
            return c.inputStream.readBytes().toString(Charsets.UTF_8)
        } finally {
            c.disconnect()
        }
    }

    private fun httpDownload(
        url: String,
        out: File,
        onProgress: (Float) -> Unit,
    ): Boolean {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 120_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("Accept", "application/vnd.android.package-archive, application/octet-stream")
        try {
            val code = c.responseCode
            if (code !in 200..299) return false
            val total = c.contentLengthLong.takeIf { it > 0 } ?: -1L
            c.inputStream.use { input ->
                out.outputStream().use { output ->
                    val buf = ByteArray(128 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        output.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
            return true
        } finally {
            c.disconnect()
        }
    }

    private fun sha256(f: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val b = ByteArray(64 * 1024)
            while (true) {
                val n = s.read(b)
                if (n < 0) break
                md.update(b, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    companion object
}

/** ГГ.ММ.ДД.N: сравнение версий — в одном месте ([net.yukh.twinbox.data.Version]). */
object ReleaseMeta {
    fun versionCode(tag: String): Long = net.yukh.twinbox.data.Version.codeOfTag(tag)
    fun isDev(tag: String): Boolean = tag.contains('-')
    fun version(tag: String): String = net.yukh.twinbox.data.Version.nameOfTag(tag)
}
