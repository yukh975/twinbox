package net.yukh.twinbox.ui.smb

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.Server
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.TextMain

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AddServerScreen(
    repo: AppRepo,
    existing: Server? = null,
    onDone: (Server) -> Unit,
    onCancel: () -> Unit,
) {
    val tv = isTvDevice()
    val pad = screenContentPad()
    val nameFocus = remember { FocusRequester() }
    val domainFocus = remember { FocusRequester() }
    val userFocus = remember { FocusRequester() }
    val passwordFocus = remember { FocusRequester() }
    val primaryFocus = remember { FocusRequester() }
    var host by remember { mutableStateOf(existing?.host.orEmpty()) }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var domain by remember { mutableStateOf(existing?.domain.orEmpty()) }
    var user by remember { mutableStateOf(existing?.user.orEmpty()) }
    var pass by remember { mutableStateOf(existing?.password.orEmpty()) }
    var message by remember { mutableStateOf("") }
    var ok by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderBackButton()
            Text(if (existing == null) appText(R.string.new_smb_server) else appText(R.string.edit_server), fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = pad)
                .verticalScroll(rememberScrollState())
                .weight(1f),
        ) {
            Text(appText(R.string.remote_hint), fontSize = 14.sp, color = TextMain)
            TvTextField(
                value = host,
                onValueChange = { host = it },
                label = appText(R.string.server_address),
                placeholder = "192.168.1.10",
                modifier = Modifier.fillMaxWidth(),
                autoFocus = tv,
                actionFocus = nameFocus,
            )
            TvTextField(
                name, { name = it }, appText(R.string.name_optional), placeholder = "NAS",
                focusRequester = nameFocus,
                actionFocus = domainFocus,
                modifier = Modifier.fillMaxWidth(),
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                maxItemsInEachRow = if (tv) 2 else 1,
            ) {
                TvTextField(
                    domain, { domain = it }, appText(if (host.startsWith("sftp:", true)) R.string.pin_host else R.string.domain), placeholder = if (host.startsWith("sftp:", true)) "SHA256:…" else "WORKGROUP",
                    focusRequester = domainFocus,
                    actionFocus = userFocus,
                    downFocus = if (tv) passwordFocus else userFocus,
                    modifier = if (tv) Modifier.width(260.dp) else Modifier.fillMaxWidth(),
                )
                TvTextField(
                    user, { user = it }, appText(R.string.username), placeholder = "guest",
                    focusRequester = userFocus,
                    actionFocus = passwordFocus,
                    modifier = if (tv) Modifier.weight(1f) else Modifier.fillMaxWidth(),
                )
            }
            TvTextField(
                pass, { pass = it }, appText(R.string.password), password = true,
                focusRequester = passwordFocus,
                actionFocus = primaryFocus,
                modifier = Modifier.fillMaxWidth(),
            )

            if (message.isNotBlank()) {
                Text(
                    message,
                    color = if (ok) Accent else Live,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(if (existing == null) appText(R.string.save_and_connect) else appText(R.string.save), {
                    if (host.isBlank()) {
                        ok = false
                        message = appText(R.string.enter_the_server_address)
                    } else {
                        val clean = host.trim().removePrefix("smb://").trim('/')
                        if ("://" in clean && runCatching {
                            net.yukh.twinbox.net.RemoteFolder(net.yukh.twinbox.data.Share("", "", clean, user = user, password = pass))
                            if (clean.startsWith("sftp:", true)) require(user.isNotBlank() && domain.trim().startsWith("SHA256:"))
                        }.isFailure) {
                            ok = false
                            message = appText(R.string.remote_invalid)
                            return@PillButton
                        }
                        val saved = if (existing == null) {
                            repo.addServer(clean, domain, user, pass, name)
                        } else {
                            existing.copy(
                                host = clean, name = name.trim().ifBlank { clean }, domain = domain.trim(),
                                user = user.trim(), password = pass, error = "",
                            ).also { repo.updateServer(it) }
                        }
                        onDone(saved)
                    }
                }, focusRequester = primaryFocus)
                PillButton(if (checking) "…" else appText(R.string.test_connection), {
                    if (host.isBlank()) {
                        ok = false; message = appText(R.string.enter_the_server_address)
                    } else {
                        checking = true; message = ""; ok = false
                        scope.launch {
                            runCatching { SmbClient.listShares(host.trim().removePrefix("smb://").trim('/'), domain, user, pass) }
                                .onSuccess { list ->
                                    ok = true
                                    message = if (list.isEmpty()) appText(R.string.connected_no_shared_folders_found)
                                    else appText(R.string.shares_found, list.size) + " · " + list.take(8).joinToString(" · ")
                                }
                                .onFailure { e -> ok = false; message = friendlySmbError(e) }
                            checking = false
                        }
                    }
                })
                PillButton(appText(R.string.cancel), onCancel)
            }
            // отступ под панель подсказок — иначе кнопки упираются в неё
            Spacer(Modifier.height(72.dp))
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.field_keyboard), "↑ ↓" to appText(R.string.fields), "BACK" to appText(R.string.back)))
    }
}
