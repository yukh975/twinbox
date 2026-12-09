package net.yukh.twinbox.update

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.app.Activity
import android.app.ActivityOptions
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.File

/**
 * Установка скачанного APK — тот же механизм, что у homepanel
 * (проверен на этом телевизоре).
 *
 * На ТВ нет экрана «Загрузки»: ACTION_VIEW_DOWNLOADS попадает в заглушку
 * Google TV и она пишет «действие не поддерживается». Поэтому байты APK
 * отдаются сессией PackageInstaller до окна «Обновить?». Не вышло сессией —
 * запасной путь ACTION_VIEW на системный установщик.
 */
object ApkInstaller {

    /** Ответ установщика приходит в MainActivity (см. handleStatus). */
    const val ACTION_INSTALL_STATUS = "net.yukh.twinbox.INSTALL_STATUS"

    val needsRetry = kotlinx.coroutines.flow.MutableStateFlow(false)

    /** Есть ли право ставить APK (Android 8+ требует «Установка неизвестных приложений»). */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Системный экран выдачи права «устанавливать из этого источника». */
    fun intentToAllowInstall(context: Context): Intent =
        Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    /**
     * Поставить скачанный APK: на ТВ — сессией, при сбое — обычным путём.
     * Вызывать из корутины: передача байтов идёт в фоне.
     */
    suspend fun install(context: Context, file: File) {
        needsRetry.value = false
        try {
            installSession(context.applicationContext, file)
        } catch (e: Exception) {
            needsRetry.value = true
            installByView(context, file)
        }
    }

    private suspend fun installSession(context: Context, file: File) =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                .apply {
                    setAppPackageName(context.packageName)
                    setSize(file.length())
                }
            val id = installer.createSession(params)
            try {
                installer.openSession(id).use { s ->
                    s.openWrite("base.apk", 0, file.length()).use { out ->
                        file.inputStream().use { it.copyTo(out, 256 * 1024) }
                        s.fsync(out)
                    }
                    // Ответ — самой активити: им же система открывает обновлённое
                    // приложение. MUTABLE обязателен — система дописывает статус.
                    val status = Intent(context, net.yukh.twinbox.MainActivity::class.java)
                        .setAction(ACTION_INSTALL_STATUS)
                        .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                        (if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0)
                    val options = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                        ActivityOptions.makeBasic()
                            .setPendingIntentCreatorBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                            .toBundle()
                    } else {
                        null
                    }
                    s.commit(PendingIntent.getActivity(context, id, status, flags, options).intentSender)
                }
            } catch (e: Exception) {
                runCatching { installer.abandonSession(id) }
                throw e
            }
        }

    /**
     * Ответ установщика из MainActivity: нужно подтверждение — открыть системное
     * окно «Обновить?»; ошибка — сказать об этом. Успех — ничего: система уже
     * открыла обновлённое приложение.
     */
    fun handleStatus(activity: Activity, intent: Intent?) {
        if (intent?.action != ACTION_INSTALL_STATUS) return
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm == null) {
                    needsRetry.value = true
                    say(activity, appText(R.string.the_system_installer_did_not_request))
                    return
                }
                runCatching { activity.startActivity(confirm) }
                    .onFailure {
                        needsRetry.value = true
                        say(activity, appText(R.string.could_not_open_the_installer_1_265, it.message))
                    }
            }
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> needsRetry.value = true
            else -> {
                needsRetry.value = true
                val msg = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
                say(activity, appText(R.string.update_failed_1_s, msg ?: appText(R.string.installer_error)))
            }
        }
    }

    private fun say(context: Context, text: String) =
        Toast.makeText(context.applicationContext, text, Toast.LENGTH_LONG).show()

    /** Запасной путь — системный установщик по ссылке на файл через FileProvider. */
    private fun installByView(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }
}
