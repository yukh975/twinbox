package net.yukh.twinbox.update

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * Проверки APK перед установкой — без них «обновись из сети» превращается в
 * дыру в безопасности телевизора:
 * 1) в APK тот же пакет, что установлен;
 * 2) версия не старее установленной (защита от отката);
 * 3) подпись — тот же сертификат, что у установленного приложения
 *    (release-сборки CI подписаны одним ключом; debug-сборка ключ не фиксирует).
 */
object ApkVerifier {

    data class Check(val ok: Boolean, val reason: String = "")

    suspend fun verify(context: Context, apk: File): Check = withContext(Dispatchers.IO) {
        val pm = context.packageManager
        val archive: PackageInfo = archiveInfo(pm, apk)
            ?: return@withContext Check(false, appText(R.string.could_not_read_the_apk))
        if (archive.packageName != context.packageName) {
            return@withContext Check(false, appText(R.string.the_apk_contains_a_different_package, archive.packageName))
        }
        val installed = installedInfo(pm, context.packageName)
            ?: return@withContext Check(false, appText(R.string.installed_package_not_found))
        if (codeOf(archive) < codeOf(installed)) {
            return@withContext Check(false, appText(R.string.the_apk_is_older_than_the))
        }
        val expected = signers(installed)
        val actual = signers(archive)
        val debugBuild = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        if (!debugBuild && expected.isNotEmpty() && actual.isNotEmpty() && expected.intersect(actual).isEmpty()) {
            return@withContext Check(false, appText(R.string.the_apk_has_a_different_signing))
        }
        Check(true)
    }

    private fun archiveInfo(pm: PackageManager, apk: File): PackageInfo? =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageArchiveInfo(
                apk.absolutePath,
                PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()),
            )
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageArchiveInfo(apk.absolutePath, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun installedInfo(pm: PackageManager, pkg: String): PackageInfo? =
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
        }

    private fun codeOf(pi: PackageInfo): Long =
        if (android.os.Build.VERSION.SDK_INT >= 28) pi.longVersionCode else {
            @Suppress("DEPRECATION")
            pi.versionCode.toLong()
        }

    @Suppress("DEPRECATION")
    private fun signers(pi: PackageInfo): Set<String> = runCatching {
        val sigs = if (android.os.Build.VERSION.SDK_INT >= 28) {
            pi.signingInfo?.apkContentsSigners ?: pi.signatures
        } else {
            pi.signatures
        }
        sigs.orEmpty().mapNotNull { s ->
            MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
                .joinToString("") { "%02x".format(it) }
        }.toSet()
    }.getOrDefault(emptySet())
}
