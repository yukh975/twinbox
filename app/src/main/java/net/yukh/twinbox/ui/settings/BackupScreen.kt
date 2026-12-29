package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.checkBackupSpace
import net.yukh.twinbox.data.BackupSpace
import net.yukh.twinbox.data.Problem
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import net.yukh.twinbox.TwinboxApp
import net.yukh.twinbox.data.*
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.theme.*
import java.io.ByteArrayOutputStream
import java.text.DateFormat
import java.util.Date

private enum class Phase { MENU, SAVE, UNLOCK, REVIEW, DELETE, DONE }

private const val RECOVERY_CODE_GROUP_SIZE = 4
private const val RECOVERY_CODE_SEPARATOR = "  "

private fun formatRecoveryCode(code: String): String =
    code.chunked(RECOVERY_CODE_GROUP_SIZE).joinToString(RECOVERY_CODE_SEPARATOR)

private val recoveryCodeTransformation = VisualTransformation { input ->
    val separatorCount = (input.length - 1).coerceAtLeast(0) / RECOVERY_CODE_GROUP_SIZE
    val groupAndSeparator = RECOVERY_CODE_GROUP_SIZE + RECOVERY_CODE_SEPARATOR.length
    val mapping = object : OffsetMapping {
        override fun originalToTransformed(offset: Int): Int {
            val separators = minOf(offset / RECOVERY_CODE_GROUP_SIZE, separatorCount)
            return offset + separators * RECOVERY_CODE_SEPARATOR.length
        }

        override fun transformedToOriginal(offset: Int): Int {
            val groups = offset / groupAndSeparator
            val digitsInGroup = minOf(offset % groupAndSeparator, RECOVERY_CODE_GROUP_SIZE)
            return groups * RECOVERY_CODE_GROUP_SIZE + digitsInGroup
        }
    }
    TransformedText(AnnotatedString(formatRecoveryCode(input.text)), mapping)
}

@Composable
fun BackupScreen(repo: AppRepo, onBack: () -> Unit) {
    val context = LocalContext.current
    val tv = isTvDevice()
    val resolver = context.contentResolver
    val scope = rememberCoroutineScope()
    var lastAction by remember { mutableStateOf(0) }
    var fromDelete by remember { mutableStateOf(false) }
    var phase by remember { mutableStateOf(Phase.MENU) }
    var cloud by remember { mutableStateOf(false) }
    var code by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<Uri?>(null) }
    var snapshot by remember { mutableStateOf<SettingsSnapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    val primary = remember { FocusRequester() }
    val cancelDelete = remember { FocusRequester() }

    fun reset() {
        fromDelete = false
        cloud = false
        selected = null
        code = ""
        snapshot = null
        message = ""
        phase = Phase.MENU
    }
    fun runTask(failure: String, action: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (_: BackupSpace) {
                repo.errors.record(Problem.STORAGE)
                message = appText(R.string.diag_storage)
            } catch (e: CloudBackup.Failure) {
                repo.errors.record(Problem.BACKUP)
                message = when (e.status) {
                    404 -> appText(R.string.backup_not_found_check_the_code)
                    429 -> appText(R.string.too_many_requests_you_can_create)
                    507 -> appText(R.string.cloud_storage_is_full_save_the)
                    else -> failure
                }
            } catch (_: Exception) {
                repo.errors.record(Problem.BACKUP)
                message = failure
            } finally {
                busy = false
            }
        }
    }
    val save = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        if (uri != null && phase == Phase.SAVE && code.isNotEmpty()) {
            runTask(appText(R.string.could_not_save_the_backup_check)) {
                withContext(Dispatchers.IO) {
                    context.checkBackupSpace()
                    val bytes = SettingsBackup.encode(repo.state.value, code.toCharArray())
                    val output = checkNotNull(resolver.openFileDescriptor(uri, "wt"))
                    android.os.ParcelFileDescriptor.AutoCloseOutputStream(output).use { stream ->
                        // Cloud document providers may only supply a pipe, without a filesystem size.
                        val stat = runCatching { android.system.Os.fstatvfs(output.fileDescriptor) }.getOrNull()
                        if (stat != null && stat.f_blocks > 0L && stat.f_bavail * stat.f_frsize < bytes.size) throw BackupSpace()
                        stream.write(bytes)
                    }
                }
                phase = Phase.DONE
                message = appText(R.string.backup_saved_keep_the_code_separate)
            }
        }
    }
    val open = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            reset()
            selected = uri
            phase = Phase.UNLOCK
        }
    }
    fun unlock() {
        val uri = selected
        if (code.length != 16) {
            message = appText(R.string.enter_all_16_digits_of_the)
            return
        }
        runTask(if (cloud) appText(R.string.could_not_retrieve_the_backup_check) else appText(R.string.check_the_code_and_file_settings)) {
            snapshot = withContext(Dispatchers.IO) {
                if (cloud) return@withContext CloudBackup.load(code)
                val out = ByteArrayOutputStream()
                checkNotNull(resolver.openInputStream(requireNotNull(uri))).use { input ->
                    val buf = ByteArray(8192)
                    while (true) {
                        val count = input.read(buf)
                        if (count < 0) break
                        require(out.size() + count <= SettingsBackup.MAX_BYTES)
                        out.write(buf, 0, count)
                    }
                }
                SettingsBackup.decode(out.toByteArray(), code.toCharArray())
            }
            if (!cloud) code = ""
            phase = Phase.REVIEW
        }
    }
    BackHandler(enabled = busy || phase != Phase.MENU) { if (!busy) { if (phase == Phase.DELETE) phase = Phase.REVIEW else reset() } }
    if (!busy && phase != Phase.UNLOCK) AutoFocus(if (phase == Phase.DELETE) cancelDelete else primary, phase)
    ScreenScaffold(appText(R.string.backup), showBack = true) {
        Column(
            Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                .padding(horizontal = screenContentPad(), vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (busy) {
                Text(if (phase == Phase.REVIEW) appText(R.string.applying_settings) else appText(R.string.processing_backup), color = TextMain)
                return@Column
            }
            when (phase) {
                Phase.MENU -> {
                    Text(appText(R.string.backups_include_iptv_smb_passwords_favorites), color = TextMain)
                    Text(appText(R.string.backup_storage_hint, CloudBackup.HOST), color = TextDim)
                    PillButton(appText(R.string.create_cloud_backup), {
                        lastAction = 0
                        reset()
                        runTask(appText(R.string.could_not_save_the_backup_check_16)) {
                            code = withContext(Dispatchers.IO) {
                                context.checkBackupSpace()
                                CloudBackup.create(repo.state.value)
                            }
                            cloud = true
                            phase = Phase.DONE
                            message = appText(R.string.the_backup_is_available)
                        }
                    }, focusRequester = primary.takeIf { lastAction == 0 })
                    PillButton(appText(R.string.restore_with_a_code), {
                        lastAction = 1
                        reset()
                        cloud = true
                        phase = Phase.UNLOCK
                    }, focusRequester = primary.takeIf { lastAction == 1 })
                    PillButton(appText(R.string.create_backup_file), {
                        lastAction = 2
                        reset()
                        code = CloudBackup.newCode()
                        phase = Phase.SAVE
                    }, focusRequester = primary.takeIf { lastAction == 2 })
                    PillButton(appText(R.string.restore_from_file), {
                        lastAction = 3
                        runCatching { open.launch(arrayOf("*/*")) }.onFailure { message = appText(R.string.no_file_picker_is_available_on) }
                    }, focusRequester = primary.takeIf { lastAction == 3 })
                    if (repo.restorePoint.exists) PillButton(appText(R.string.rollback_settings), {
                        lastAction = 4
                        reset()
                        runTask(appText(R.string.could_not_restore_settings)) {
                            snapshot = withContext(Dispatchers.IO) { repo.restorePoint.read() }
                            phase = Phase.REVIEW
                        }
                    }, focusRequester = primary.takeIf { lastAction == 4 })
                }
                Phase.SAVE, Phase.DONE -> {
                    if (code.isNotBlank()) {
                        Text(appText(R.string.recovery_code), color = TextMain)
                        Text(formatRecoveryCode(code), color = Accent, fontSize = 26.sp)
                        if (phase == Phase.DONE && cloud && !tv) {
                            PillButton(appText(R.string.copy_recovery_code), {
                                val clipboard = context.getSystemService(ClipboardManager::class.java)
                                if (clipboard != null) {
                                    val clip = ClipData.newPlainText(appText(R.string.recovery_code), code)
                                    clip.description.extras = PersistableBundle().apply {
                                        putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                    }
                                    clipboard.setPrimaryClip(clip)
                                    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                                        Toast.makeText(context, appText(R.string.recovery_code_copied), Toast.LENGTH_SHORT).show()
                                    }
                                }
                            })
                        }
                        Text(appText(R.string.you_need_the_code_to_open), color = TextDim)
                    }
                    if (phase == Phase.SAVE) {
                        PillButton(appText(R.string.save_to_file), {
                            runCatching { save.launch("Twinbox-${System.currentTimeMillis()}.tbox") }
                                .onFailure { message = appText(R.string.no_app_is_available_to_save) }
                        }, focusRequester = primary)
                        PillButton(appText(R.string.cancel), ::reset)
                    } else PillButton(appText(R.string.done), onBack, focusRequester = primary)
                }
                Phase.UNLOCK -> {
                    Text(if (cloud) appText(R.string.cloud_backup) else appText(R.string.backup_from_file), color = TextMain)
                    TvTextField(
                        value = code,
                        onValueChange = { code = it.filter { c -> c in '0'..'9' }.take(16) },
                        label = appText(R.string.label_16_digit_recovery_code),
                        keyboardType = KeyboardType.Number,
                        visualTransformation = recoveryCodeTransformation,
                        autoFocus = tv,
                        actionFocus = primary,
                        onDone = ::unlock,
                    )
                    PillButton(appText(R.string.check_backup), ::unlock, focusRequester = primary)
                    PillButton(appText(R.string.cancel), ::reset)
                }
                Phase.REVIEW -> snapshot?.let { copy ->
                    Text(appText(R.string.backup_from) + DateFormat.getDateTimeInstance().format(Date(copy.createdAt)), color = TextMain)
                    Text(appText(R.string.playlists_1_s_smb_servers_2, copy.state.playlists.size, copy.state.servers.size, copy.state.favoriteChannels.size), color = TextMain)
                    Text(appText(R.string.your_current_settings_passwords_and_watch), color = Accent)
                    Text(appText(R.string.rollback_note), color = TextDim)
                    PillButton(appText(R.string.replace_settings), {
                        runTask(appText(R.string.could_not_restore_settings)) {
                            repo.restoreSettings(copy)
                            if (copy.state.playlists.isNotEmpty()) {
                                (context.applicationContext as TwinboxApp).appScope.launch { repo.sync(force = true) }
                            }
                            reset()
                            phase = Phase.DONE
                            message = appText(R.string.settings_restored)
                        }
                    }, focusRequester = primary.takeUnless { fromDelete })
                    PillButton(appText(R.string.cancel), ::reset)
                    if (cloud) PillButton(appText(R.string.delete_cloud_backup), {
                        fromDelete = true
                        phase = Phase.DELETE
                    }, focusRequester = primary.takeIf { fromDelete })
                }
                Phase.DELETE -> {
                    Text(appText(R.string.permanently_delete_the_cloud_backup_settings), color = TextMain)
                    PillButton(appText(R.string.delete), {
                        runTask(appText(R.string.could_not_delete_the_backup_check)) {
                            withContext(Dispatchers.IO) { CloudBackup.delete(code) }
                            reset()
                            phase = Phase.DONE
                            message = appText(R.string.cloud_backup_deleted)
                        }
                    })
                    PillButton(appText(R.string.cancel), { phase = Phase.REVIEW }, focusRequester = cancelDelete)
                }
            }
            if (message.isNotBlank()) Text(message, color = TextMain)
        }
    }
}
