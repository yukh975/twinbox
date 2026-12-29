package net.yukh.twinbox.ui.device

import android.content.ActivityNotFoundException
import android.net.Uri
import android.content.Intent
import android.os.Build
import android.provider.MediaStore
import androidx.compose.ui.platform.LocalContext
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.ShareKind
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.*

@Composable
internal fun DeviceScreen(repo: AppRepo, onGoogle: () -> Unit, open: (String) -> Unit) {
    val state by repo.state.collectAsStateWithLifecycle()
    val sources = state.shares.filter { it.local }
    val scope = rememberCoroutineScope()
    val focus = remember { FocusRequester() }
    var last by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var remove by remember { mutableStateOf<Share?>(null) }
    val tv = isTvDevice()
    val focused = last.takeIf { id -> (tv && id == "google-photos") || sources.any { it.id == id } } ?: ""
    AutoFocus(focus, focused)

    fun attach(uris: List<Uri>, folder: Boolean) {
        if (busy || uris.isEmpty()) return
        busy = true
        error = 0
        scope.launch {
            try {
                val id = repo.addDeviceMedia(uris, folder)
                last = id
                open(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error = R.string.device_error
            } finally {
                busy = false
            }
        }
    }
    val context = LocalContext.current
    val cloudSettings = remember(context, tv) {
        if (tv || Build.VERSION.SDK_INT < 33) null
        else Intent(MediaStore.ACTION_PICK_IMAGES_SETTINGS).takeIf { it.resolveActivity(context.packageManager) != null }
    }
    val gallery = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { attach(it, false) }
    val files = rememberLauncherForActivityResult(OpenMultipleDocuments()) { attach(it, false) }
    val directory = rememberLauncherForActivityResult(OpenDocumentTree()) { uri ->
        if (uri != null) attach(listOf(uri), true)
    }
    fun pick(action: () -> Unit) {
        if (busy) return
        error = 0
        try {
            action()
        } catch (_: ActivityNotFoundException) {
            error = R.string.device_missing
        } catch (_: SecurityException) {
            error = R.string.device_error
        }
    }

    ScreenScaffold(appText(R.string.device_media), showBack = true) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = screenContentPad()),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsRow(appText(R.string.device_add), appText(R.string.device_add_hint),
                focusRequester = focus.takeIf { focused.isEmpty() }) {
                pick { gallery.launch(PickVisualMediaRequest(PickVisualMedia.ImageAndVideo)) }
            }
            if (tv) {
                SettingsRow(appText(R.string.gp_title), appText(R.string.gp_hint),
                    focusRequester = focus.takeIf { focused == "google-photos" }) {
                    last = "google-photos"
                    onGoogle()
                }
            }
            if (cloudSettings != null) {
                SettingsRow(appText(R.string.device_cloud), appText(R.string.device_cloud_hint)) {
                    pick { context.startActivity(cloudSettings) }
                }
            }
            if (tv) SettingsRow(appText(R.string.usb_source), appText(R.string.usb_help)) {
                pick {
                    val volume = context.getSystemService(android.os.storage.StorageManager::class.java)
                        ?.storageVolumes?.firstOrNull { it.isRemovable && it.state in setOf(
                            android.os.Environment.MEDIA_MOUNTED, android.os.Environment.MEDIA_MOUNTED_READ_ONLY) }
                    val initial = volume?.uuid?.let { android.provider.DocumentsContract.buildDocumentUri(
                        "com.android.externalstorage.documents", "$it:") }
                    directory.launch(initial)
                }
            }
            SettingsRow(appText(R.string.device_folder), appText(R.string.device_folder_hint)) {
                pick { directory.launch(null) }
            }
            SettingsRow(appText(R.string.device_files)) {
                pick { files.launch(arrayOf("image/*", "video/*")) }
            }
            if (error != 0) Text(appText(error), color = Live)
            if (busy) Text(appText(R.string.opening_folder), color = TextDim)
            for (source in sources) {
                key(source.id) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SettingsRow(source.displayName, if (source.kind == ShareKind.GALLERY) source.picks.size.toString()
                                else state.smbFolderPaths[source.id].orEmpty(), focusRequester = focus.takeIf { focused == source.id }) {
                                if (!busy) {
                                    last = source.id
                                    open(source.id)
                                }
                            }
                        }
                        PillButton(appText(R.string.device_remove), { if (!busy) remove = source })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    remove?.let { source ->
        PhotoDialog(source.displayName, { remove = null }) { confirm ->
            Text(appText(R.string.device_keep_original), color = TextDim)
            PillButton(appText(R.string.device_remove), {
                remove = null
                busy = true
                scope.launch {
                    try {
                        repo.disconnect(source)
                        last = ""
                    } finally {
                        busy = false
                    }
                }
            }, focusRequester = confirm)
        }
    }
}
