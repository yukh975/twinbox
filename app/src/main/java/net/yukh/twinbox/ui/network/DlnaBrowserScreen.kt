package net.yukh.twinbox.ui.network

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.net.DlnaClient
import net.yukh.twinbox.net.DlnaPage
import net.yukh.twinbox.net.DlnaServer
import net.yukh.twinbox.net.NetworkMedia
import net.yukh.twinbox.ui.common.RestoreListFocus
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.TvTextField
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.readClipboardText
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim

internal class DlnaBrowserState {
    var openedServer: String? = null
    var servers by mutableStateOf(emptyList<DlnaServer>())
    var manualServers = emptyList<DlnaServer>()
    var server by mutableStateOf<DlnaServer?>(null)
    var folders by mutableStateOf(emptyList<DlnaFolder>())
    private val pages = LinkedHashMap<String, DlnaDirectoryPage>(4, 0.75f, true)

    fun page(key: String): DlnaDirectoryPage? = pages[key]

    fun cache(key: String, page: DlnaDirectoryPage) {
        pages[key] = page
        if (pages.size > 4) pages.remove(pages.keys.first())
    }

    var discovered by mutableStateOf(false)
}

internal class DlnaFolder(val id: String, val title: String) {
    var openedId: String? = null
    var start = 0
    var history = emptyList<Int>()
}
internal data class DlnaDirectoryPage(val result: DlnaPage, val history: List<Int>, val start: Int)


@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DlnaBrowserScreen(state: DlnaBrowserState, onPlay: (NetworkMedia) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val tv = isTvDevice()
    val firstFocus = remember { FocusRequester() }
    val manualFocus = remember { FocusRequester() }
    var manual by remember { mutableStateOf(false) }
    var address by remember { mutableStateOf("") }
    var manualJob by remember { mutableStateOf<Job?>(null) }
    var scanning by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }

    suspend fun scan() {
        scanning = true
        error = ""
        try {
            val detected = DlnaClient.discover(context)
            state.servers = (detected + state.manualServers).distinctBy { it.control }
            state.discovered = true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = appText(R.string.dlna_discovery_failed)
            state.discovered = true
        } finally {
            scanning = false
        }
    }
    LaunchedEffect(Unit) {
        if (!state.discovered && state.server == null && state.servers.isEmpty()) scan()
    }

    fun enter(server: DlnaServer) {
        state.openedServer = server.control.toString()
        error = ""
        state.server = server
        state.folders = listOf(DlnaFolder("0", server.name))
    }

    fun goBack() {
        if (manual) {
            manualJob?.cancel()
            manual = false
            error = ""
        } else if (state.folders.size > 1) {
            state.folders = state.folders.dropLast(1)
        } else {
            state.server = null
            state.folders = emptyList()
        }
    }
    BackHandler(manual || state.server != null, onBack = ::goBack)

    val server = state.server
    val folder = state.folders.lastOrNull()
    if (server != null && folder != null) {
        key(server.control, folder.id) {
            DlnaDirectory(state, server, folder, onPlay, ::goBack)
        }
    } else if (manual) {
        fun connect() {
            if (scanning) return
            val location = address
            manualJob = scope.launch {
                scanning = true
                error = ""
                try {
                    val found = DlnaClient.describe(location)
                    state.manualServers = (listOf(found) + state.manualServers).distinctBy { it.control }
                    state.servers = (listOf(found) + state.servers).distinctBy { it.control }
                    state.discovered = true
                    manual = false
                    enter(found)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    error = appText(R.string.dlna_description_failed)
                } finally {
                    scanning = false
                }
            }
        }
        ScreenScaffold(appText(R.string.dlna_add_by_address)) {
            Column(
                Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = screenContentPad(), vertical = 8.dp),
            ) {
                TvTextField(
                    address, { address = it }, appText(R.string.dlna_description_address),
                    placeholder = "http://192.168.1.10:8200/rootDesc.xml",
                    autoFocus = tv, actionFocus = manualFocus, onDone = ::connect,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    PillButton(appText(R.string.dlna_connect), ::connect, focusRequester = manualFocus)
                    PillButton(appText(R.string.paste_from_clipboard), { address = readClipboardText(context) })
                    PillButton(appText(R.string.cancel), ::goBack)
                }
                if (scanning) Text(appText(R.string.dlna_connecting), color = TextDim)
                if (error.isNotBlank()) Text(error, color = Live)
            }
        }
    } else {
        val list = rememberLazyListState()
        val add = state.openedServer == ""
        val selected = state.servers.firstOrNull { it.control.toString() == state.openedServer } ?: state.servers.firstOrNull()
        val row = if (add || selected == null) 0 else
            1 + state.servers.indexOf(selected) + (if (scanning) 1 else 0) + (if (error.isNotBlank()) 1 else 0)
        if (tv) RestoreListFocus(list, row, firstFocus, state.servers.isNotEmpty())
        ScreenScaffold("DLNA / UPnP", subtitle = appText(R.string.dlna_network_libraries)) {
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = screenContentPad()), state = list,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                item {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        PillButton(
                            appText(R.string.refresh),
                            { if (!scanning) scope.launch { scan() } },
                            focusRequester = firstFocus.takeIf { !add && selected == null },
                        )
                        PillButton(appText(R.string.dlna_add_by_address), {
                            if (!scanning) { state.openedServer = ""; error = ""; manual = true }
                        }, focusRequester = firstFocus.takeIf { add })
                    }
                }
                if (scanning) item { Text(appText(R.string.dlna_discovering), color = TextDim) }
                if (error.isNotBlank()) item { Text(error, color = Live) }
                if (!scanning && state.discovered && state.servers.isEmpty()) {
                    item { Text(appText(R.string.dlna_no_servers), color = TextDim) }
                }
                items(state.servers, key = { it.control.toString() }) { item ->
                    SettingsRow(
                        item.name, item.control.host.orEmpty(),
                        focusRequester = firstFocus.takeIf { !add && item == selected },
                    ) { enter(item) }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DlnaDirectory(
    state: DlnaBrowserState,
    server: DlnaServer,
    folder: DlnaFolder,
    onPlay: (NetworkMedia) -> Unit,
    onBack: () -> Unit,
) {
    val cacheKey = "${server.control}\u0000${folder.id}"
    var data by remember { mutableStateOf(state.page(cacheKey)) }
    var loading by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<Pair<Int, List<Int>>?>(null) }
    val focus = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val tv = isTvDevice()

    suspend fun load(start: Int, history: List<Int>) {
        if (loading) return
        loading = true
        retry = null
        try {
            val batch = DlnaClient.browse(server, folder.id, start)
            val page = DlnaDirectoryPage(batch.copy(entries = batch.entries.distinctBy { it.id }), history, start)
            if (start != folder.start) folder.openedId = null
            folder.start = start
            folder.history = history
            state.cache(cacheKey, page)
            listState.scrollToItem(0)
            data = page
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            retry = start to history
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { if (data == null) load(folder.start, folder.history) }
    val entries = data?.result?.entries.orEmpty()
    val selected = entries.indexOfFirst { it.id == folder.openedId }.coerceAtLeast(0)
    if (tv && entries.isNotEmpty()) RestoreListFocus(listState, selected, focus, data?.start)
    else if (tv) net.yukh.twinbox.ui.common.AutoFocus(focus)
    ScreenScaffold(folder.title, actions = {
        PillButton(appText(R.string.back), onBack, focusRequester = focus.takeIf { entries.isEmpty() })
    }) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(entries, key = { it.id }) { entry ->
                SettingsRow(
                    entry.title,
                    trailing = if (entry.media == null) "›" else "",
                    focusRequester = focus.takeIf { entry == entries.getOrNull(selected) },
                ) {
                    val media = entry.media
                    folder.openedId = entry.id
                    if (media == null) state.folders = state.folders + DlnaFolder(entry.id, entry.title)
                    else onPlay(media)
                }
            }
            val page = data
            val failed = retry
            if (loading) item { Text(appText(R.string.opening_folder), color = TextDim) }
            if (failed != null) {
                item {
                    Text(appText(R.string.could_not_open_folder), color = Live)
                    PillButton(appText(R.string.retry), { scope.launch { load(failed.first, failed.second) } })
                }
            }
            if (!loading && page != null) {
                val previous = page.history.lastOrNull()
                val next = page.result.nextIndex
                if (previous != null || next != null) {
                    item {
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (previous != null) PillButton(appText(R.string.dlna_previous_page), {
                                scope.launch { load(previous, page.history.dropLast(1)) }
                            })
                            if (next != null) PillButton(appText(R.string.dlna_next_page), {
                                scope.launch { load(next, page.history + page.start) }
                            })
                        }
                    }
                }
                if (entries.isEmpty()) item { Text(appText(R.string.dlna_no_media), color = TextDim) }
            }
        }
    }
}
