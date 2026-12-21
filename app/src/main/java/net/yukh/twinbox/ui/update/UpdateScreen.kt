package net.yukh.twinbox.ui.update

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.yukh.twinbox.BuildConfig
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.PanelHi
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain
import net.yukh.twinbox.update.ApkInstaller
import net.yukh.twinbox.update.ApkVerifier
import net.yukh.twinbox.update.UpdateChecker

// Не Dialog: в диалоге на Android TV фокус оставался на фоне и кнопки не нажимались.
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun UpdateScreen(
    checker: UpdateChecker,
    autoCheck: Boolean,
    onDismiss: () -> Unit,
) {
    var result by remember { mutableStateOf<UpdateChecker.Result?>(null) }
    var progress by remember { mutableStateOf(-1f) }
    var error by remember { mutableStateOf("") }
    var apk by remember { mutableStateOf<java.io.File?>(null) }
    val needsRetry by ApkInstaller.needsRetry.collectAsState()
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val primaryFocus = remember { FocusRequester() }

    fun install(file: java.io.File) {
        scope.launch {
            runCatching { ApkInstaller.install(context, file) }
                .onFailure { error = appText(R.string.could_not_open_the_installer_1, it.message) }
        }
    }

    fun download(avail: UpdateChecker.Result.Available) {
        if (progress >= 0f) return
        error = ""
        progress = 0f
        scope.launch {
            runCatching {
                val file = checker.download(avail.release) { p -> progress = p }
                val check = ApkVerifier.verify(context, file)
                if (!check.ok) {
                    file.delete()
                    error(appText(R.string.apk_rejected_1_s, check.reason))
                } else {
                    apk = file
                    install(file)
                }
            }.onFailure { error = it.message ?: appText(R.string.download_failed) }
            progress = -1f
        }
    }

    LaunchedEffect(Unit) { result = checker.check() }
    LaunchedEffect(result) {
        if (result is UpdateChecker.Result.None) {
            delay(2200)
            onDismiss()
        }
    }
    LaunchedEffect(lifecycle, result is UpdateChecker.Result.Available, apk, needsRetry) {
        if (result is UpdateChecker.Result.Available) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                primaryFocus.requestWhenReady()
            }
        }
    }

    val pad = screenContentPad()
    val tv = isTvDevice()
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = 24.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderBackButton()
            Column(Modifier.weight(1f)) {
                Text(appText(R.string.update), fontSize = 30.sp, color = TextMain)
                Text(
                    appText(R.string.installed_version_1_s_updates_are, BuildConfig.VERSION_NAME, net.yukh.twinbox.update.UpdateConfig.DEFAULT_GITHUB_REPO),
                    fontSize = 14.sp, color = TextDim,
                )
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = pad)
                .verticalScroll(rememberScrollState())
                .weight(1f),
        ) {
            when (val r = result) {
                null -> Text(appText(R.string.checking_releases), color = TextDim, fontSize = 16.sp)
                is UpdateChecker.Result.None -> {
                    Text(r.reason, color = TextMain, fontSize = 20.sp)
                }
                is UpdateChecker.Result.Available -> {
                    Text(appText(R.string.version_1_s_is_available, r.release.version), color = Accent, fontSize = 22.sp)
                    if (r.release.notes.isNotBlank()) {
                        Text(
                            r.release.notes,
                            color = TextDim, fontSize = 14.sp, maxLines = if (tv) 4 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 8.dp),
                        )
                    }
                    val file = apk
                    if (progress >= 0f) {
                        Spacer(Modifier.height(16.dp))
                        Box(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(PanelHi)) {
                            Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(8.dp).background(Accent))
                        }
                        Text(appText(R.string.downloaded_1_s, (progress * 100).toInt()), color = TextDim, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                    }
                    Spacer(Modifier.height(24.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when {
                            file != null && needsRetry -> PillButton(
                                appText(R.string.install_again),
                                { install(file) },
                                focusRequester = primaryFocus,
                            )
                            file != null -> PillButton(appText(R.string.installing), {}, focusRequester = primaryFocus)
                            else -> PillButton(
                                if (progress >= 0f) appText(R.string.downloading) else appText(R.string.download_and_update),
                                {
                                    if (ApkInstaller.canInstall(context)) {
                                        download(r)
                                    } else {
                                        error = appText(R.string.allow_installs_from_this_source_then)
                                        runCatching { context.startActivity(ApkInstaller.intentToAllowInstall(context)) }
                                    }
                                },
                                focusRequester = primaryFocus,
                            )
                        }
                        PillButton(appText(R.string.later), onDismiss)
                    }
                }
            }
            if (error.isNotBlank()) {
                Text(error, color = Live, fontSize = 15.sp, modifier = Modifier.padding(top = 16.dp))
            }
            if (!autoCheck) {
                Text(appText(R.string.checking_for_updates_on_startup_is), color = TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 12.dp))
            }
            Spacer(Modifier.height(72.dp))
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.select), "↑ ↓" to appText(R.string.buttons), "BACK" to appText(R.string.back)))
    }
}
