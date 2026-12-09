package net.yukh.twinbox.update

/**
 * Ключ подписи релизов (AES-256-GCM, стандартный JCE). Hex-ключ CI подставляет
 * в эту строку при теге (из переменной TWINBOX_RELEASE_KEY_HEX, защищённые
 * переменные) — так «подписать» релиз может только тот, у кого есть ключ.
 * Пусто — сборка не умеет принимать обновления (только локальная переустановка).
 */
object AeadSigningKey {
    const val AEAD_KEY_HEX = ""
    val keyBytes: ByteArray?
        get() = AEAD_KEY_HEX.takeIf { it.length == 64 }
            ?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray()
    val isConfigured: Boolean get() = keyBytes != null
}

/** Где брать обновления. Можно переопределить в настройках (форк, другой инстанс). */
object UpdateConfig {
    /**
     * ПУБЛИЧНЫЙ источник релизов — GitHub.
     * GitHub Releases API отдаёт последний релиз анонимно, вместе с SHA-256
     * ассета (поле digest) — поэтому приложение сверяет APK до установки.
     */
    const val DEFAULT_GITHUB_API = "https://api.github.com"
    const val DEFAULT_GITHUB_REPO = "yukh975/twinbox"

    /** Канал установки: "" — стабильный, "dev" — сборочный (CI задаёт -PappChannel=dev) */
    const val INSTALLED_CHANNEL = ""
    /**
     * Отпечаток(SHA-256) сертификата, которым подписаны РЕЛИЗНЫЕ сборки. Заполняет CI
     * из ANDROID_KEYSTORE_* при теге (`-PappCertSha256=…`); пусто — отпечаток первого
     * установленного APK (debug-подпись при установке через adb с компьютера).
     */
    const val EXPECTED_SIGNER_SHA256 = ""
}
