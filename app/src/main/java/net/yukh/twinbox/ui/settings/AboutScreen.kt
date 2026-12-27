package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.ui.common.AmbientDialogKeys
import net.yukh.twinbox.update.NoticeCheck
import net.yukh.twinbox.update.ReleaseNotice
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.twinbox.BuildConfig
import net.yukh.twinbox.R
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.QrView
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.TextMain
import net.yukh.twinbox.update.UpdateConfig

@Composable
fun AboutScreen(
    repo: AppRepo,
    release: ReleaseNotice?,
    checkRelease: suspend () -> NoticeCheck,
    notices: net.yukh.twinbox.update.ReleaseNotices? = null,
    onCheckUpdates: () -> Unit,
) {
    if (BuildConfig.GOOGLE_PLAY) {
        PlayAboutScreen(release, checkRelease, notices)
        return
    }
    val state by repo.state.collectAsStateWithLifecycle()
    val firstFocus = remember { FocusRequester() }
    val uriHandler = LocalUriHandler.current
    var projectQrUrl by remember { mutableStateOf<String?>(null) }
    var project by rememberSaveable { mutableStateOf(if (BuildConfig.SELF_UPDATE) -1 else 0) }
    fun openProject(index: Int, url: String) {
        project = index
        try {
            uriHandler.openUri(url)
        } catch (_: IllegalArgumentException) {
            projectQrUrl = url
        } catch (_: SecurityException) {
            projectQrUrl = url
        }
    }

    val list = androidx.compose.foundation.lazy.rememberLazyListState()
    val row = when {
        !BuildConfig.SELF_UPDATE -> project + 2
        project < 0 -> 2
        else -> project + 5
    }
    if (projectQrUrl == null) net.yukh.twinbox.ui.common.RestoreListFocus(list, row, firstFocus)
    ScreenScaffold(stringResource(R.string.about_app_title), showBack = true) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = list,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 9.dp)) {
                    Text("Twinbox ${BuildConfig.VERSION_NAME}",
                        fontSize = 17.sp, color = TextMain)
                }
            }

            if (BuildConfig.SELF_UPDATE) {
                item { SectionTitle(stringResource(R.string.about_updates)) }
                item {
                    SettingsRow(
                        title = stringResource(R.string.about_check_updates),
                        subtitle = "GitHub: ${UpdateConfig.DEFAULT_GITHUB_REPO}",
                        focusRequester = firstFocus.takeIf { project < 0 },
                        onClick = { project = -1; onCheckUpdates() },
                    )
                }
                item {
                    SettingsRow(
                        stringResource(R.string.about_auto_update),
                        stringResource(if (state.autoUpdate) R.string.about_auto_update_on else R.string.about_auto_update_off),
                    ) { repo.setAutoUpdate(!state.autoUpdate) }
                }
            }

            item { SectionTitle(stringResource(R.string.our_projects)) }
            item {
                SettingsRow(
                    "TermiPort",
                    stringResource(R.string.project_termiport_description),
                    focusRequester = firstFocus.takeIf { project == 0 },
                ) {
                    openProject(0, "https://termiport.com/")
                }
            }
            item {
                SettingsRow(
                    stringResource(R.string.project_currency_name),
                    stringResource(R.string.project_currency_description), focusRequester = firstFocus.takeIf { project == 1 },
                ) { openProject(1, "https://f-droid.org/packages/net.yukh.currency/") }
            }
            item {
                SettingsRow("3X-UI Manager", stringResource(R.string.project_xui_description), focusRequester = firstFocus.takeIf { project == 2 }) {
                    openProject(2, "https://yukh.net/3x-ui-manager/")
                }
            }
            item {
                SettingsRow(
                    stringResource(R.string.project_xui_manual_name),
                    stringResource(R.string.project_xui_manual_description), focusRequester = firstFocus.takeIf { project == 3 },
                ) { openProject(3, "https://github.com/yukh975/3X-UI-Manual") }
            }
            item {
                SettingsRow("netadm.pro", stringResource(R.string.project_netadm_description), focusRequester = firstFocus.takeIf { project == 4 }) {
                    openProject(4, "https://netadm.pro")
                }
            }
        }
    }
    projectQrUrl?.let { url ->
        val closeFocus = remember { FocusRequester() }
        AlertDialog(
            onDismissRequest = { projectQrUrl = null },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(stringResource(R.string.project_link_scan))
                    QrView(url, size = 160)
                    Text(url)
                }
            },
            confirmButton = {
                AmbientDialogKeys()
                AutoFocus(closeFocus)
                PillButton(
                    stringResource(R.string.project_link_close),
                    onClick = { projectQrUrl = null },
                    focusRequester = closeFocus,
                )
            },
        )
    }
}
