package net.yukh.twinbox.ui.smb

import net.yukh.twinbox.ui.common.wakeFocus
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.buttonSurface
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.favoriteFolders
import net.yukh.twinbox.data.smbCounts
import net.yukh.twinbox.data.Server
import net.yukh.twinbox.data.isOn
import net.yukh.twinbox.ui.common.RestoreListFocus
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.foundation.lazy.rememberLazyListState
import net.yukh.twinbox.ui.common.EmptyState
import net.yukh.twinbox.ui.common.FocusBg
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.HeaderBackButton
import net.yukh.twinbox.ui.common.HintBar
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.Panel
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

@Composable
fun ServerListScreen(
    repo: AppRepo,
    onOpenServer: (Server) -> Unit,
) {
    val state by repo.state.collectAsStateWithLifecycle()
    val firstFocus = remember { FocusRequester() }
    val pad = screenContentPad()
    val tv = isTvDevice()
    var opened by rememberSaveable { mutableStateOf("") }
    val servers = state.servers.sortedByDescending { it.lastUsed }
    val list = rememberLazyListState()
    val selected = servers.indexOfFirst { it.id == opened }.coerceAtLeast(0)
    if (servers.isNotEmpty()) RestoreListFocus(list, selected, firstFocus)

    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 24.dp else 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            HeaderBackButton()
            Column(Modifier.weight(1f)) {
                Text(appText(R.string.smb_shares), fontSize = if (tv) 30.sp else 22.sp, color = TextMain)
                Text(
                    if (state.servers.isEmpty()) appText(R.string.smb_server_address_username_and_password)
                    else smbCounts(state.servers.size, state.favoriteFolders().count { !it.first.local }),
                    fontSize = 14.sp, color = TextDim,
                )
            }
        }

        Box(Modifier.weight(1f)) {
            if (state.servers.isEmpty()) {
                EmptyState(
                    title = appText(R.string.no_servers),
                    hint = appText(R.string.add_a_server_in_settings),
                )
            } else {
                LazyColumn(Modifier.padding(horizontal = pad), state = list, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(servers, key = { _, it -> it.id }) { index, s ->
                        val sharesOfServer = state.shares.filter { it.isOn(s) && !it.share.endsWith('$') }
                        ServerRow(s, sharesOfServer.size, if (index == selected) firstFocus else null) {
                            opened = s.id
                            onOpenServer(s)
                        }
                    }
                    item { Spacer(Modifier.height(4.dp)) }
                }
            }
        }
        if (tv) HintBar(listOf("OK" to appText(R.string.open), "↑ ↓" to appText(R.string.list), "BACK" to appText(R.string.back)))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun ShareRow(
    name: String,
    favorite: Boolean,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    focusRequester: FocusRequester? = null,
    openModifier: Modifier = Modifier,
    starModifier: Modifier = Modifier,
    onOpenMenu: (() -> Unit)? = null,
    watched: Boolean = false,
) {
    val tv = isTvDevice()
    val openSrc = remember { MutableInteractionSource() }
    val starSrc = remember { MutableInteractionSource() }
    val focused by openSrc.collectIsFocusedAsState()
    val starFocus by starSrc.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (focused || starFocus) FocusBg else Panel)
            .border(2.dp, if (focused) Accent else Color.Transparent, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .wakeFocus()
                .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
                .then(openModifier)
                .let {
                    if (onOpenMenu == null) it.clickable(openSrc, indication = null, onClick = onOpen)
                    else it.combinedClickable(openSrc, indication = null, onLongClick = onOpenMenu, onClick = onOpen)
                }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Folder, null, tint = if (focused) Accent else TextDim, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(14.dp))
            Text(name, modifier = Modifier.weight(1f), fontSize = 18.sp, color = if (focused) Accent else TextMain, maxLines = if (tv) 1 else Int.MAX_VALUE, overflow = TextOverflow.Ellipsis)
            if (watched) WatchStatusIcon(true)
        }
        Box(
            Modifier
                .size(40.dp)
                .buttonSurface()
                .then(starModifier)
                .clickable(starSrc, indication = null, onClick = onToggleFavorite),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (favorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                contentDescription = if (favorite) appText(R.string.remove_from_favorites) else appText(R.string.add_to_favorites),
                tint = when {
                    starFocus -> Color.White
                    favorite -> TextMain
                    else -> TextDim
                },
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun ServerRow(server: Server, sharesCount: Int, focusRequester: FocusRequester?, onClick: () -> Unit) {
    FocusRow(onClick = onClick, focusRequester = focusRequester) { focused ->
        Icon(Icons.Filled.Folder, null, tint = if (focused) Accent else TextDim, modifier = Modifier.size(26.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(server.name.ifBlank { server.host }, fontSize = 18.sp, color = if (focused) Accent else TextMain)
            Text(
                buildString {
                    if ("://" !in server.host) append("smb://")
                    append(server.host)
                    append(" · ").append(server.user.ifBlank { appText(R.string.guest) })
                    if (sharesCount > 0) append(appText(R.string.shares)).append(sharesCount)
                    if (server.error.isNotBlank()) append(" · ").append(server.error)
                },
                fontSize = 13.sp, color = if (server.error.isNotBlank()) Live else TextDim,
            )
        }
        if (server.error.isBlank()) Text("→", fontSize = 20.sp, color = TextDim)
    }
}

fun friendlySmbError(e: Throwable): String {
    if (e is net.yukh.twinbox.net.FingerprintRequired) return appText(R.string.verify_host_key, e.fingerprint)
    val chain = generateSequence(e) { it.cause }.take(8).toList()
    val m = chain.joinToString(" ") { it.message.orEmpty() }.lowercase()
    return when {
        chain.any { it is java.net.UnknownHostException } -> appText(R.string.server_not_found)
        "logon" in m || "password" in m -> appText(R.string.incorrect_username_or_password)
        "access_denied" in m || "access denied" in m -> appText(R.string.access_denied)
        "bad_network_name" in m || "network name cannot be found" in m -> appText(R.string.share_not_found_on_the_server)
        "object_name_not_found" in m || "cannot find the file" in m -> appText(R.string.file_or_folder_not_found)
        chain.any { it is java.net.ConnectException || it is java.net.SocketTimeoutException || it is java.net.NoRouteToHostException } ||
            "failed to connect" in m || "timed out" in m -> appText(R.string.server_is_not_responding)
        else -> chain.mapNotNull { it.message?.takeIf(String::isNotBlank) }.distinct().joinToString(": ")
            .ifBlank { chain.last().javaClass.simpleName }
    }
}
