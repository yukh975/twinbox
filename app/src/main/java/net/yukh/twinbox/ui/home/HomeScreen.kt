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
import androidx.compose.material.icons.filled.Folder
import androidx.compose.ui.text.style.TextOverflow
import net.yukh.twinbox.data.orderedCards
import net.yukh.twinbox.data.defaultShelves
import net.yukh.twinbox.data.orderedShelves
import androidx.compose.runtime.key
import androidx.compose.ui.platform.testTag
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Photo
import net.yukh.twinbox.ui.photos.PhotoRequest
import net.yukh.twinbox.ui.photos.frameRequest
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
    onFrame: (PhotoRequest) -> Unit = {},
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
    val continuing = remember(st.resumeCard, st.resume, st.shares, hidden, st.continueCount, st.dismissedVideos) {
        if (HomeSection.CONTINUE in hidden) emptyList() else st.continueVideos()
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
    val menuFocus = remember { FocusRequester() }
    val firstCards = remember { defaultShelves.associateWith { FocusRequester() } }
    val shelves = st.orderedShelves().mapNotNull { section ->
        val list = when (section) {
            HomeSection.CONTINUE -> continueState.takeIf { continuing.isNotEmpty() }
            HomeSection.FOLDERS -> favoriteFoldersState.takeIf { favorites.isNotEmpty() }
            HomeSection.FAVORITES -> favoriteChannelsState.takeIf { favChannels.isNotEmpty() }
            HomeSection.RECENT -> recentChannelsState.takeIf { recentChannels.isNotEmpty() }
            else -> null
        }
        list?.let { section to it }
    }
    val style = ShelfStyle(st.cardSize.coerceIn(80, 125) / 100f, st.cardCaptions)
    val cardFocus = remember { FocusRequester() }
    val shelf = when (lastTile) {
        7 -> continueState.takeIf { continuing.isNotEmpty() }
        8 -> favoriteFoldersState.takeIf { favorites.isNotEmpty() }
        9 -> favoriteChannelsState.takeIf { favChannels.isNotEmpty() }
        10 -> recentChannelsState.takeIf { recentChannels.isNotEmpty() }
        else -> null
    }
    val selected = when (lastTile) {
        7 -> continuing.indexOfFirst { it.first.key == cardId }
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
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Twinbox", modifier = Modifier.weight(1f), fontSize = if (compact) 26.sp else 34.sp,
                fontWeight = FontWeight.SemiBold, color = Accent)
            if (tv && st.showClock) androidx.compose.ui.viewinterop.AndroidView(modifier = Modifier.testTag("home-clock"), factory = { ctx ->
                android.widget.TextClock(ctx).apply {
                    textSize = 18f
                    setTextColor(android.graphics.Color.WHITE)
                }
            })
        }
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
            if (HomeSection.FRAME !in hidden) st.frameRequest()?.let { request ->
                add(SectionCard("frame", Icons.Filled.Photo, appText(R.string.ph_home_frame),
                    appText(R.string.ph_show)) { lastTile = 13; onFrame(request) })
            }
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
        fun focusRow(index: Int) {
            if (index < 0) {
                menuFocus.requestFocus()
                return
            }
            val (section, list) = shelves.getOrNull(index) ?: return
            scope.launch {
                list.scrollToItem(0)
                firstCards.getValue(section).requestWhenReady()
            }
        }
        SectionGrid(cards.orderedCards(st.homeOrder) { it.id }, restore = shelf == null && focusedTile != 11, returnFocus = menuFocus, reduceMotion = st.reduceMotion,
            cardScale = style.scale, captionsVisible = style.captions) { focusRow(0) }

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

        @Composable
        fun ContinueShelf(indexInHome: Int, navigation: Modifier, firstCard: FocusRequester) {
            Spacer(Modifier.height(30.dp))
            Text(appText(R.string.continue_watching), fontSize = 22.sp, color = TextMain)
            Spacer(Modifier.height(10.dp))
            LazyRow(modifier = navigation, state = continueState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(continuing, key = { _, pair -> pair.first.key }) { index, (card, share) ->
                    val position = st.resume.getValue(card.key)
                    val file = card.key.substringAfter('|')
                    val folder = listOf(if (share.local) share.displayName else share.host,
                        share.share.takeUnless { share.extraProtocol }.orEmpty(), file.substringBeforeLast('/', ""))
                        .filter { it.isNotBlank() }.joinToString("/")
                    val hideFocus = remember { FocusRequester() }
                    val ownFocus = remember { FocusRequester() }
                    val itemFocus = if (index == 0) firstCard else ownFocus
                    var hideFocused by remember { mutableStateOf(false) }
                    Box(Modifier.fillParentMaxWidth(if (continuing.size == 1) 1f else if (tv) .47f else .88f)) {
                        val focus = Modifier.focusRequester(itemFocus)
                            .let { if (lastTile == 7 && index == selected) it.focusRequester(cardFocus) else it }
                        Row(focus.fillMaxWidth().focusProperties { right = hideFocus }.buttonSurface().clickable {
                            lastTile = 7
                            cardId = card.key
                            onResumeFile(share.id, file)
                        }.padding(start = 12.dp, top = 12.dp, end = 48.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            val preview by repo.previews.file.collectAsState()
                            if (preview != null && card == st.resumeCard) {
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
                                .focusProperties { left = itemFocus }
                                .onPreviewKeyEvent { it.key == Key.DirectionRight && index == continuing.lastIndex }
                                .wakeFocus()
                                .onFocusChanged { hideFocused = it.isFocused }
                                .clickable(role = Role.Button) {
                                    if (tv) {
                                        focusRow(if (indexInHome < shelves.lastIndex) indexInHome + 1 else indexInHome - 1)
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
        @Composable
        fun FolderShelf(navigation: Modifier, firstCard: FocusRequester) {
            Spacer(Modifier.height(30.dp))
            Text(appText(R.string.favorites), fontSize = 22.sp, color = TextMain)
            Spacer(Modifier.height(10.dp))
            LazyRow(modifier = navigation, state = favoriteFoldersState, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                itemsIndexed(favorites, key = { _, (s, path) -> favoriteKey(s.id, path) }) { index, (s, path) ->
                    val modifier = if (index == 0) {
                        Modifier.focusRequester(firstCard)
                    } else Modifier
                    val target = if (lastTile == 8 && index == selected) modifier.focusRequester(cardFocus) else modifier
                    FavoriteShareCard(s, path, target, style) {
                        cardId = favoriteKey(s.id, path)
                        lastTile = 8
                        onOpenShare(s.id, path)
                    }
                }
            }
        }
        shelves.forEachIndexed { index, (section, list) ->
            key(section) {
                val first = firstCards.getValue(section)
                // Vertical moves always enter the first card, including from the close button.
                val navigation = Modifier.onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    when (event.key) {
                        Key.DirectionUp -> focusRow(index - 1)
                        Key.DirectionDown -> focusRow(index + 1)
                        else -> return@onPreviewKeyEvent false
                    }
                    true
                }
                when (section) {
                    HomeSection.CONTINUE -> ContinueShelf(index, navigation, first)
                    HomeSection.FOLDERS -> FolderShelf(navigation, first)
                    HomeSection.FAVORITES, HomeSection.RECENT -> {
                        val favorite = section == HomeSection.FAVORITES
                        val tile = if (favorite) 9 else 10
                        ChannelShelf(
                            appText(if (favorite) R.string.favorite_channels else R.string.recently_watched_channels),
                            if (favorite) favChannels else recentChannels, epg, list, first, selected,
                            cardFocus.takeIf { lastTile == tile }, navigation, style,
                        ) { channel ->
                            cardId = channel.id
                            lastTile = tile
                            repo.setChannelGroup(if (favorite) FAVORITE_CHANNELS else channel.group)
                            onPlayChannel(channel)
                        }
                    }
                    else -> Unit
                }
            }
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
    firstCard: FocusRequester,
    selected: Int,
    cardFocus: FocusRequester?,
    modifier: Modifier,
    style: ShelfStyle,
    onPlay: (TvChannel) -> Unit,
) {
    if (channels.isEmpty()) return
    Spacer(Modifier.height(36.dp))
    Text(title, fontSize = 22.sp, color = TextMain)
    Spacer(Modifier.height(10.dp))
    LazyRow(modifier = modifier, state = listState, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        itemsIndexed(channels, key = { _, ch -> ch.id }) { index, ch ->
            val modifier = if (index == 0) Modifier.focusRequester(firstCard) else Modifier
            val target = if (index == selected && cardFocus != null) modifier.focusRequester(cardFocus) else modifier
            val now = if (style.captions) epg.now(M3u.epgKeys(ch))?.title.orEmpty() else ""
            ChannelCard(ch, now, target, style) { onPlay(ch) }
        }
    }
}

internal data class ShelfStyle(val scale: Float = 1f, val captions: Boolean = true)

@Composable
private fun FavoriteShareCard(
    s: net.yukh.twinbox.data.Share, path: String, modifier: Modifier, style: ShelfStyle, onClick: () -> Unit,
) {
    val title = path.substringAfterLast('/').ifBlank { s.displayName }
    val detail = if (s.local) s.displayName else if (path.isBlank()) s.host else "${s.name} · ${s.host}"
    if (!isTvDevice()) {
        PhoneShelfCard(title, detail, modifier, onClick, style) {
            Icon(Icons.Filled.Folder, null, Modifier.size(42.dp * style.scale), tint = Accent)
        }
        return
    }
    Column(modifier.width(196.dp * style.scale).buttonSurface().clickable(onClick = onClick).padding(12.dp * style.scale)) {
        Text("★", fontSize = 18.sp, color = Accent)
        Spacer(Modifier.height(6.dp * style.scale))
        Text(title, fontSize = 18.sp, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (style.captions) Text(detail, fontSize = 12.sp, color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// Matching slots keep all three phone shelves stable as guide data arrives.
@Composable
internal fun PhoneShelfCard(
    title: String, detail: String, modifier: Modifier, onClick: () -> Unit,
    style: ShelfStyle = ShelfStyle(), artwork: @Composable () -> Unit,
) {
    Column(modifier.width(190.dp * style.scale).buttonSurface().clickable(onClick = onClick).padding(10.dp * style.scale)) {
        ShelfArtwork(style.scale, artwork)
        Spacer(Modifier.height(8.dp))
        Text(title, fontSize = 15.sp, lineHeight = 19.sp, color = TextMain,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (style.captions) Text(detail, fontSize = 12.sp, lineHeight = 16.sp, color = TextDim,
            minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ShelfArtwork(scale: Float, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxWidth().height(76.dp * scale).clip(RoundedCornerShape(8.dp)).background(Color(0xFF0B0E12)),
        contentAlignment = Alignment.Center) { content() }
}

@Composable
private fun ChannelCard(ch: TvChannel, now: String, modifier: Modifier, style: ShelfStyle, onClick: () -> Unit) {
    val group = channelGroupLabel(ch.group)
    val artwork: @Composable () -> Unit = {
        if (ch.logo.isNotBlank()) {
            AsyncImage(model = ch.logo, contentDescription = null, contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(6.dp))
        } else Text(ch.name.take(2), fontSize = 26.sp, color = TextDim)
    }
    if (!isTvDevice()) {
        PhoneShelfCard(ch.name, listOf(group, now).filter { it.isNotBlank() }.joinToString("\n"),
            modifier, onClick, style, artwork)
        return
    }
    Column(modifier.width(190.dp * style.scale).buttonSurface().clickable(onClick = onClick).padding(10.dp * style.scale)) {
        Box {
            ShelfArtwork(style.scale, artwork)
            if (now.isNotBlank()) {
                Box(Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp))
                    .background(Live).padding(horizontal = 5.dp, vertical = 1.dp)) {
                    Text(if (now.length > 18) now.take(18) + "…" else now, fontSize = 10.sp, color = TextMain)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(ch.name, fontSize = 15.sp, color = TextMain, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (style.captions) Text(group, fontSize = 12.sp, color = TextDim, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

internal fun net.yukh.twinbox.data.AppState.latestVideo(): Pair<net.yukh.twinbox.data.ResumeCard, net.yukh.twinbox.data.Share>? {
    val card = resumeCard ?: return null
    if ((resume[card.key] ?: 0L) <= 0) return null
    val share = shares.firstOrNull { it.id == card.key.substringBefore('|') } ?: return null
    return card to share
}

internal fun net.yukh.twinbox.data.AppState.continueVideos(): List<Pair<net.yukh.twinbox.data.ResumeCard, net.yukh.twinbox.data.Share>> {
    val first = latestVideo()
    if (continueCount <= 1) return listOfNotNull(first)
    return buildList {
        if (first != null) add(first)
        for (key in resume.keys.toList().asReversed()) {
            if (size >= continueCount.coerceAtMost(10)) break
            if (key == first?.first?.key || key in dismissedVideos || resume.getValue(key) <= 0L ||
                key.substringAfterLast('.').lowercase() !in net.yukh.twinbox.smb.SmbItem.VIDEO_EXT) continue
            val source = shares.firstOrNull { it.id == key.substringBefore('|') } ?: continue
            add(net.yukh.twinbox.data.ResumeCard(key, 0L) to source)
        }
    }
}
