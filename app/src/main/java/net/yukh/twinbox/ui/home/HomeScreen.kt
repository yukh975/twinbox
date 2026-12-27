package net.yukh.twinbox.ui.home

import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.buttonSurface
import net.yukh.twinbox.ui.common.wakeFocus
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.launch
import net.yukh.twinbox.BuildConfig
import net.yukh.twinbox.R
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.HomeSection
import net.yukh.twinbox.ui.player.clock
import net.yukh.twinbox.data.favoriteFolders
import net.yukh.twinbox.data.smbCounts
import net.yukh.twinbox.data.favoriteKey
import net.yukh.twinbox.iptv.Epg
import net.yukh.twinbox.iptv.M3u
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.requestWhenReady
import net.yukh.twinbox.ui.common.SectionCard
import net.yukh.twinbox.ui.common.SectionGrid
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.iptv.FAVORITE_CHANNELS
import net.yukh.twinbox.ui.iptv.RECENT_CHANNELS
import net.yukh.twinbox.ui.iptv.channelGroupLabel
import net.yukh.twinbox.ui.iptv.channelsInGroup
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

@Composable
fun HomeScreen(
    repo: AppRepo,
    onTv: () -> Unit,
    onGuide: () -> Unit,
    onSmb: () -> Unit,
    onDlna: () -> Unit,
    onOpenLink: () -> Unit,
    onSettings: () -> Unit,
    onAbout: () -> Unit,
    onPlayChannel: (TvChannel) -> Unit,
    incomingLink: String? = null,
    onLinkConsumed: () -> Unit,
    onImported: (String) -> Unit,
    updateAvailable: Boolean = false,
    onOpenUpdate: () -> Unit = {},
    onResumeFile: (String, String) -> Unit,
    onDevice: () -> Unit = {},
    onOpenShare: (shareId: String, path: String) -> Unit = { _, _ -> },
    release: () -> net.yukh.twinbox.update.ReleaseNotice? = { null },
) {
    val st by repo.state.collectAsState()
    val channels by repo.channels.collectAsState()
    val epg by repo.epg.collectAsState()
    val sync by repo.sync.collectAsState()
    val tv = isTvDevice()
    var lastTile by rememberSaveable { mutableStateOf(0) }
    val hidden = st.hiddenSections
    var cardId by rememberSaveable { mutableStateOf("") }
    val favorites = if (HomeSection.FOLDERS in hidden) emptyList() else remember(st.favorites, st.shares) { st.favoriteFolders() }
    val unfinished = remember(st.resumeCard, st.resume, st.shares, hidden) {
        if (HomeSection.CONTINUE in hidden) null else st.latestVideo()
    }
    val continueState = rememberLazyListState()
    val favChannels = if (HomeSection.FAVORITES in hidden) emptyList() else remember(channels, st.favoriteChannels) {
        channelsInGroup(channels, FAVORITE_CHANNELS, st.favoriteChannels, emptyList())
    }
    val recentChannels = if (HomeSection.RECENT in hidden) emptyList() else remember(channels, st.recentChannels) {
        channelsInGroup(channels, RECENT_CHANNELS, emptyList(), st.recentChannels)
            .distinctBy { it.id }
            .take(10)
    }
    val favoriteFoldersState = rememberLazyListState()
    val favoriteChannelsState = rememberLazyListState()
    val recentChannelsState = rememberLazyListState()
    val resumeFocus = remember { FocusRequester() }
    val hideFocus = remember { FocusRequester() }
    val menuFocus = remember { FocusRequester() }
    val firstShelf = when {
        favorites.isNotEmpty() -> favoriteFoldersState
        favChannels.isNotEmpty() -> favoriteChannelsState
        recentChannels.isNotEmpty() -> recentChannelsState
        else -> null
    }
    val firstCard = remember { FocusRequester() }
    val cardFocus = remember { FocusRequester() }
    val shelf = when (lastTile) {
        7 -> continueState.takeIf { unfinished != null }
        8 -> favoriteFoldersState.takeIf { favorites.isNotEmpty() }
        9 -> favoriteChannelsState.takeIf { favChannels.isNotEmpty() }
        10 -> recentChannelsState.takeIf { recentChannels.isNotEmpty() }
        else -> null
    }
    val selected = when (lastTile) {
        8 -> favorites.indexOfFirst { (share, path) -> favoriteKey(share.id, path) == cardId }
        9 -> favChannels.indexOfFirst { it.id == cardId }
        10 -> recentChannels.indexOfFirst { it.id == cardId }
        else -> 0
    }.coerceAtLeast(0)
    val focusedTile = if ((lastTile in 7..10 && shelf == null) || (lastTile == 11 && !updateAvailable)) 3 else lastTile
    if (tv && shelf != null) net.yukh.twinbox.ui.common.RestoreListFocus(shelf, selected, cardFocus)
    if (tv && focusedTile == 11) net.yukh.twinbox.ui.common.AutoFocus(cardFocus)
    val scope = rememberCoroutineScope()

    BoxWithConstraints(
        Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        val compact = !tv || maxWidth < 980.dp
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(screenContentPad())) {
        if (updateAvailable) {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(Accent.copy(alpha = 0.12f)).padding(horizontal = 18.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(appText(R.string.twinbox_update_available), color = Accent, fontSize = 16.sp, modifier = Modifier.weight(1f))
                PillButton(appText(R.string.refresh), { lastTile = 11; onOpenUpdate() }, focusRequester = cardFocus.takeIf { focusedTile == 11 })
            }
            Spacer(Modifier.height(18.dp))
        }
        Text("Twinbox", fontSize = if (compact) 26.sp else 34.sp, fontWeight = FontWeight.SemiBold, color = Accent)
        Spacer(Modifier.height(if (compact) 16.dp else 22.dp))

        val cards = buildList {
            if (HomeSection.IPTV !in hidden) {
                val status = when {
                    sync.updatingPlaylists() -> sync.text
                    channels.isNotEmpty() -> appText(R.string.channels_1_s_82, channels.size)
                    st.playlists.isNotEmpty() -> sync.text.ifBlank { appText(R.string.refreshing_playlist) }
                    else -> appText(R.string.no_playlist_added)
                }
                add(SectionCard("tv", Icons.Filled.LiveTv, appText(R.string.television), status,
                    appText(R.string.short_tv), if (sync.updatingPlaylists()) appText(R.string.refreshing_playlists) else status,
                ) {
                    lastTile = 0
                    repo.setChannelGroup(FAVORITE_CHANNELS)
                    onTv()
                })
            }
            if (HomeSection.GUIDE !in hidden) add(SectionCard("guide", Icons.Filled.CalendarMonth,
                appText(R.string.tv_guide), when {
                    sync.updatingGuide() && epg.channels.isEmpty() -> appText(R.string.refreshing_guide)
                    channels.isEmpty() && st.playlists.isEmpty() -> appText(R.string.no_channels)
                    epg.channels.isEmpty() -> appText(R.string.not_loaded_yet)
                    else -> appText(R.string.now_and_next)
                }, appText(R.string.short_guide)) { lastTile = 1; onGuide() })
            if (HomeSection.SMB !in hidden) {
                val count = st.favoriteFolders().count { !it.first.local }
                val servers = st.servers.size
                val description = if (servers == 0) appText(R.string.not_set_up) else smbCounts(servers, count)
                add(SectionCard("files", Icons.Filled.Storage, appText(R.string.smb_shares), description,
                    appText(R.string.short_files),
                    if (count > 0 && servers > 0) appText(R.string.short_counts, servers, count) else description,
                ) { lastTile = 2; onSmb() })
            }
            if (HomeSection.DEVICE !in hidden) add(SectionCard("device", Icons.Filled.PhotoLibrary,
                appText(R.string.device_media), appText(R.string.device_sources), appText(R.string.short_device))
                { lastTile = 12; onDevice() })
            if (HomeSection.DLNA !in hidden) add(SectionCard("dlna", Icons.Filled.Cast,
                "DLNA / UPnP", appText(R.string.dlna_network_libraries), "DLNA", appText(R.string.short_libraries))
                { lastTile = 5; onDlna() })
            if (HomeSection.LINK !in hidden) add(SectionCard("link", Icons.Filled.Link,
                appText(R.string.open_network_link), "HTTP, HTTPS, RTSP", appText(R.string.short_link))
                { lastTile = 6; onOpenLink() })
            add(SectionCard("settings", Icons.Filled.Settings, appText(R.string.settings),
                appText(R.string.playlists_epg_smb)) { lastTile = 3; onSettings() })
            add(SectionCard("about", Icons.Filled.Info, stringResource(R.string.about_app_title),
                stringResource(if (BuildConfig.GOOGLE_PLAY) R.string.about_play_subtitle else R.string.about_app_subtitle),
                appText(R.string.short_about), appText(if (BuildConfig.GOOGLE_PLAY) R.string.short_privacy else R.string.about_app_subtitle),
                updateLabel = { release()?.let { stringResource(R.string.notice_new, it.versionName) } })
                { lastTile = 4; onAbout() })
        }
        fun openShelf() {
            val list = firstShelf ?: return
            scope.launch {
                list.scrollToItem(0)
                firstCard.requestWhenReady()
            }
        }
        // Enter the resume action, never the dismiss control, when returning from a shelf.
        fun shelfNavigation(list: LazyListState): Modifier {
            if (unfinished == null || firstShelf !== list) return Modifier
            return Modifier.onPreviewKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionUp) return@onPreviewKeyEvent false
                resumeFocus.requestFocus()
                true
            }
        }
        SectionGrid(cards, restore = shelf == null && focusedTile != 11, returnFocus = menuFocus) {
            if (unfinished != null) scope.launch { resumeFocus.requestWhenReady() }
            else openShelf()
        }

        if (incomingLink != null) {
            Spacer(Modifier.height(24.dp))
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(appText(R.string.open_this_link_in_twinbox), fontSize = 18.sp, color = TextMain)
                    Text(incomingLink, fontSize = 12.sp, color = TextDim, maxLines = if (tv) 1 else Int.MAX_VALUE)
                }
                PillButton(appText(R.string.add_playlist_93), { onImported(incomingLink); onLinkConsumed() })
            }
        }

        if (unfinished != null) {
            Spacer(Modifier.height(30.dp))
            Text(appText(R.string.continue_watching), fontSize = 22.sp, color = TextMain)
            Spacer(Modifier.height(10.dp))
            val (card, share) = unfinished
            val position = st.resume.getValue(card.key)
            val file = card.key.substringAfter('|')
            val folder = listOf(if (share.local) share.displayName else share.host, share.share, file.substringBeforeLast('/', ""))
                .filter { it.isNotBlank() }.joinToString("/")
            LazyRow(state = continueState) {
                item {
                    // Geometric focus search from a full-width card lands in the middle of the row.
                    var hideFocused by remember { mutableStateOf(false) }
                    Box(
                        Modifier.fillParentMaxWidth().focusProperties { up = menuFocus }.onPreviewKeyEvent { event ->
                            if (event.type != KeyEventType.KeyDown || event.key != Key.DirectionDown ||
                                firstShelf == null) return@onPreviewKeyEvent false
                            openShelf()
                            true
                        },
                    ) {
                        val focus = Modifier.focusRequester(resumeFocus)
                            .let { if (lastTile == 7) it.focusRequester(cardFocus) else it }
                        Row(focus.fillMaxWidth().focusProperties { right = hideFocus }.buttonSurface().clickable {
                            lastTile = 7
                            onResumeFile(share.id, file)
                        }.padding(start = 12.dp, top = 12.dp, end = 48.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val preview by repo.previews.file.collectAsState()
                            if (preview != null) {
                                AsyncImage(preview, null,
                                    Modifier.width(if (tv) 144.dp else 96.dp).padding(end = 12.dp).aspectRatio(16f / 9f))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(file.substringAfterLast('/'), fontSize = 16.sp, color = TextMain)
                                Text(folder, fontSize = 13.sp, color = TextDim)
                                Text(appText(R.string.resume_at) + position.clock(), fontSize = 13.sp, color = Accent)
                            }
                        }
                        Box(
                            Modifier.align(Alignment.TopEnd).size(48.dp)
                                .focusRequester(hideFocus)
                                .focusProperties { left = resumeFocus }
                                .onPreviewKeyEvent { it.key == Key.DirectionRight }
                                .wakeFocus()
                                .onFocusChanged { hideFocused = it.isFocused }
                                .clickable(role = Role.Button) {
                                    if (tv) {
                                        if (firstShelf == null) menuFocus.requestFocus()
                                        else openShelf()
                                    }
                                    repo.dismissResumeCard(card)
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Close, contentDescription = appText(R.string.hide_resume_card),
                                tint = if (hideFocused) Bg else TextDim,
                                modifier = Modifier.size(32.dp)
                                    .background(if (hideFocused) Accent else Color.Transparent, CircleShape)
                                    .padding(5.dp),
                            )
                        }
                    }
                }
            }
        }
        if (favorites.isNotEmpty()) {
            Spacer(Modifier.height(30.dp))
            Text(appText(R.string.favorites), fontSize = 22.sp, color = TextMain)
            Spacer(Modifier.height(10.dp))
            LazyRow(modifier = shelfNavigation(favoriteFoldersState), state = favoriteFoldersState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(favorites, key = { _, (s, path) -> favoriteKey(s.id, path) }) { index, (s, path) ->
                    val modifier = if (index == 0 && firstShelf === favoriteFoldersState) {
                        Modifier.focusRequester(firstCard)
                    } else Modifier
                    val target = if (lastTile == 8 && index == selected) modifier.focusRequester(cardFocus) else modifier
                    FavoriteShareCard(s, path, target) {
                        cardId = favoriteKey(s.id, path)
                        lastTile = 8
                        onOpenShare(s.id, path)
                    }
                }
            }
        }
        ChannelShelf(
            appText(R.string.favorite_channels), favChannels, epg, favoriteChannelsState,
            firstCard.takeIf { firstShelf === favoriteChannelsState }, selected, cardFocus.takeIf { lastTile == 9 },
            shelfNavigation(favoriteChannelsState),
        ) { channel ->
            cardId = channel.id
            lastTile = 9
            repo.setChannelGroup(FAVORITE_CHANNELS)
            onPlayChannel(channel)
        }
        ChannelShelf(
            appText(R.string.recently_watched_channels), recentChannels, epg, recentChannelsState,
            firstCard.takeIf { firstShelf === recentChannelsState }, selected, cardFocus.takeIf { lastTile == 10 },
            shelfNavigation(recentChannelsState),
        ) { channel ->
            cardId = channel.id
            lastTile = 10
            // Keep channel switching in a stable group, as in the IPTV Recent category.
            repo.setChannelGroup(channel.group)
            onPlayChannel(channel)
        }
        Text("Twinbox ${net.yukh.twinbox.BuildConfig.VERSION_NAME}",
            modifier = Modifier.padding(top = 12.dp), color = TextDim, fontSize = 12.sp)
    }
    }
}

@Composable
private fun ChannelShelf(
    title: String,
    channels: List<TvChannel>,
    epg: Epg,
    listState: LazyListState,
    firstCard: FocusRequester?,
    selected: Int,
    cardFocus: FocusRequester?,
    modifier: Modifier,
    onPlay: (TvChannel) -> Unit,
) {
    if (channels.isEmpty()) return
    Spacer(Modifier.height(36.dp))
    Text(title, fontSize = 22.sp, color = TextMain)
    Spacer(Modifier.height(10.dp))
    LazyRow(modifier = modifier, state = listState, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
            val modifier = if (index == 0 && firstCard != null) Modifier.focusRequester(firstCard) else Modifier
            val target = if (index == selected && cardFocus != null) modifier.focusRequester(cardFocus) else modifier
            ChannelCard(ch, epg.now(M3u.epgKeys(ch))?.title.orEmpty(), target) { onPlay(ch) }
        }
    }
}

@Composable
private fun FavoriteShareCard(s: net.yukh.twinbox.data.Share, path: String, modifier: Modifier, onClick: () -> Unit) {
    val tv = isTvDevice()
    Column(
        modifier
            .width(196.dp)
            .buttonSurface()
            .clickable(onClick = onClick)
            .padding(12.dp),
    ) {
        Text("★", fontSize = 18.sp, color = Accent)
        Spacer(Modifier.height(6.dp))
        Text(path.substringAfterLast('/').ifBlank { s.displayName }, fontSize = 18.sp, color = TextMain, maxLines = if (tv) 1 else Int.MAX_VALUE)
        Text(if (s.local) s.displayName else if (path.isBlank()) s.host else "${s.name} · ${s.host}", fontSize = 12.sp, color = TextDim, maxLines = if (tv) 1 else Int.MAX_VALUE)
    }
}

@Composable
private fun ChannelCard(ch: TvChannel, now: String, modifier: Modifier, onClick: () -> Unit) {
    val tv = isTvDevice()
    Column(
        modifier
            .width(190.dp)
            .buttonSurface()
            .clickable(onClick = onClick)
            .padding(10.dp),
    ) {
        Box(
            Modifier.fillMaxWidth().height(76.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B0E12)),
            contentAlignment = Alignment.Center,
        ) {
            if (ch.logo.isNotBlank()) {
                AsyncImage(model = ch.logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(6.dp))
            } else {
                Text(ch.name.take(2), fontSize = 26.sp, color = TextDim)
            }
            if (tv && now.isNotBlank()) {
                Box(
                    Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(Live).padding(horizontal = 5.dp, vertical = 1.dp),
                ) {
                    Text(if (now.length > 18) now.take(18) + "…" else now, fontSize = 10.sp, color = TextMain)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(ch.name, fontSize = 15.sp, color = TextMain, maxLines = if (tv) 1 else Int.MAX_VALUE)
        Text(channelGroupLabel(ch.group), fontSize = 12.sp, color = TextDim, maxLines = if (tv) 1 else Int.MAX_VALUE)
        if (!tv && now.isNotBlank()) Text(now, fontSize = 12.sp, color = TextDim)
    }
}

internal fun net.yukh.twinbox.data.AppState.latestVideo(): Pair<net.yukh.twinbox.data.ResumeCard, net.yukh.twinbox.data.Share>? {
    val card = resumeCard ?: return null
    if ((resume[card.key] ?: 0L) <= 0) return null
    val share = shares.firstOrNull { it.id == card.key.substringBefore('|') } ?: return null
    return card to share
}
