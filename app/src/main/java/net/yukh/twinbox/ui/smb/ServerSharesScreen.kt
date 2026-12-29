package net.yukh.twinbox.ui.smb

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.Server
import net.yukh.twinbox.data.shareId
import net.yukh.twinbox.smb.SmbClient
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ServerSharesScreen(
    repo: AppRepo,
    server: Server,
    onOpen: (shareId: String) -> Unit,
    onEdit: () -> Unit,
    onDeleted: () -> Unit,
) {
    var shares by remember(server.id) { mutableStateOf<List<String>>(emptyList()) }
    var error by remember(server.id) { mutableStateOf("") }
    var loading by remember(server.id) { mutableStateOf(true) }
    var refresh by remember { mutableStateOf(0) }
    var confirmDelete by remember { mutableStateOf(false) }
    val state by repo.state.collectAsStateWithLifecycle()
    val refreshFocus = remember { FocusRequester() }
    val editFocus = remember { FocusRequester() }
    val shareFocus = remember { FocusRequester() }
    var editing by rememberSaveable { mutableStateOf(false) }
    var opened by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(server.host, server.domain, server.user, server.password, refresh) {
        loading = true
        error = ""
        runCatching { SmbClient.listShares(server) }
            .onSuccess { list -> shares = list; repo.touchServer(server.id) }
            .onFailure { e -> error = friendlySmbError(e); repo.setServerError(server.id, error) }
        loading = false
    }
    LaunchedEffect(loading, error) {
        when {
            editing -> editFocus.requestWhenReady()
            loading -> refreshFocus.requestWhenReady()
            error.isNotBlank() -> editFocus.requestWhenReady()
            shares.isNotEmpty() -> shareFocus.requestWhenReady()
            else -> refreshFocus.requestWhenReady()
        }
    }
    LaunchedEffect(confirmDelete) {
        if (confirmDelete) {
            delay(4_000)
            confirmDelete = false
        }
    }

    val pad = screenContentPad()
    val tv = isTvDevice()
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Column(Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                HeaderBackButton()
                Text(server.name.ifBlank { server.host }, fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
            }
            Text(appText(R.string.smb_1_s_2_s, if ("://" in server.host) server.host else "smb://${server.host}", server.user.ifBlank { appText(R.string.guest) }), fontSize = 14.sp, color = TextDim)
            Spacer(Modifier.height(10.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PillButton(appText(R.string.refresh), { editing = false; refresh++ }, focusRequester = refreshFocus)
                PillButton(appText(R.string.edit), { editing = true; onEdit() }, focusRequester = editFocus)
                PillButton(if (confirmDelete) appText(R.string.press_again_to_delete) else appText(R.string.delete), {
                    if (confirmDelete) {
                        repo.removeServer(server.id)
                        onDeleted()
                    } else {
                        confirmDelete = true
                    }
                })
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = pad)
                .verticalScroll(rememberScrollState())
                .weight(1f),
        ) {
            when {
                loading -> Text(appText(R.string.connecting_to_1_s, server.host), color = TextDim, fontSize = 18.sp)
                error.isNotBlank() -> Text(error, color = Live, fontSize = 18.sp)
                shares.isEmpty() -> Text(appText(R.string.no_shared_folders_on_this_server), color = TextDim, fontSize = 18.sp)
                else -> Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val focusIndex = shares.indexOf(opened).coerceAtLeast(0)
                    shares.forEachIndexed { index, name ->
                        val id = shareId(server.host, name)
                        val toHeader = if (index == 0) Modifier.focusProperties { up = refreshFocus } else Modifier
                        ShareRow(
                            name = name,
                            openModifier = toHeader,
                            starModifier = toHeader,
                            favorite = id in state.favorites,
                            onOpen = { editing = false; opened = name; repo.rememberShare(server, name); onOpen(id) },
                            onToggleFavorite = { repo.rememberShare(server, name); repo.toggleFavorite(id) },
                            focusRequester = if (index == focusIndex) shareFocus else null,
                        )
                    }
                }
            }
            Spacer(Modifier.height(72.dp))
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.connect), "★" to appText(R.string.favorites_146), "BACK" to appText(R.string.back)))
    }
}
