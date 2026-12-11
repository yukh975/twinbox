package net.yukh.twinbox.ui.settings

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import kotlinx.coroutines.delay
import net.yukh.twinbox.AppLanguage
import net.yukh.twinbox.Routes
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.iptvBufferSeconds
import net.yukh.twinbox.data.favoriteFolders
import net.yukh.twinbox.data.smbCounts
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.FocusRow
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.isTvDevice
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.Live
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain
import java.text.SimpleDateFormat
import java.util.Locale

@Composable
fun SettingsScreen(repo: AppRepo, nav: NavHostController, refreshAll: () -> Unit) {
    val language = AppLanguage.current(LocalContext.current)
    val state by repo.state.collectAsStateWithLifecycle()
    val sync by repo.sync.collectAsStateWithLifecycle()
    val firstFocus = remember { FocusRequester() }
    var armed by remember { mutableStateOf<String?>(null) }
    val loadedAt = remember { SimpleDateFormat("dd.MM HH:mm", Locale.getDefault()) }
    AutoFocus(firstFocus)
    LaunchedEffect(armed) {
        if (armed != null) {
            delay(4_000)
            armed = null
        }
    }

    ScreenScaffold(appText(R.string.settings)) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item {
                SettingsRow(appText(R.string.app_language), appText(language.labelRes), focusRequester = firstFocus) {
                    nav.navigate(Routes.LANGUAGE)
                }
            }

            item { SectionTitle("IPTV") }
            items(state.playlists, key = { it.id }) { pl ->
                val confirm = armed == pl.id
                SettingsRow(
                    title = pl.name,
                    subtitle = when {
                        confirm -> appText(R.string.press_ok_again_to_delete_the)
                        pl.error.isNotBlank() -> pl.error
                        else -> appText(R.string.channels_1_s, pl.channelCount) + if (pl.loadedAt > 0) " · " + loadedAt.format(pl.loadedAt) else ""
                    },
                    trailing = appText(R.string.delete_46),
                    error = confirm || pl.error.isNotBlank(),
                ) {
                    if (confirm) {
                        armed = null
                        repo.removePlaylist(pl.id)
                    } else {
                        armed = pl.id
                    }
                }
            }
            item {
                SettingsRow(appText(R.string.add_playlist)) { nav.navigate(Routes.ADD_PLAYLIST) }
            }
            item {
                SettingsRow(
                    appText(R.string.refresh_playlists_and_guide),
                    when {
                        sync.running -> sync.text
                        sync.text.isNotBlank() -> sync.text
                        else -> appText(R.string.download_playlists_and_guide_again)
                    },
                    error = sync.failed,
                    busy = sync.running,
                    onClick = refreshAll,
                )
            }
            item {
                SettingsRow(appText(R.string.program_guide), state.epgUrl.ifBlank { appText(R.string.from_the_playlists_x_tvg_url) }) { nav.navigate(Routes.EPG) }
            }

            item {
                SettingsRow(appText(R.string.iptv_buffer), appText(R.string.label_1_s_s, state.iptvBufferSeconds())) { nav.navigate(Routes.IPTV_BUFFER) }
            }

            item {
                SettingsRow(
                    appText(R.string.hide_adult_categories),
                    checked = state.hideAdultCategories,
                ) { repo.setHideAdultCategories(!state.hideAdultCategories) }
            }

            item { SectionTitle(appText(R.string.smb_shares)) }
            item {
                SettingsRow(
                    appText(R.string.network),
                    smbCounts(state.servers.size, state.favoriteFolders().size),
                ) { nav.navigate(Routes.SMB) }
            }
            item { SettingsRow(appText(R.string.add_server)) { nav.navigate(Routes.ADD_SERVER) } }

            item { SectionTitle(appText(R.string.player)) }
            item {
                SettingsRow(appText(R.string.video_view_mode), videoViewModeLabel(state.videoViewMode)) {
                    nav.navigate(Routes.VIDEO_VIEW_MODE)
                }
            }
            item {
                SettingsRow(
                    appText(R.string.when_a_file_ends),
                    if (state.autoNext) appText(R.string.play_the_next_file_in_the) else appText(R.string.return_to_the_file_list),
                ) { repo.setAutoNext(!state.autoNext) }
            }
            item {
                SettingsRow(
                    appText(R.string.smb_file_buffer),
                    appText(R.string.label_1_s_s, state.bufferSec),
                ) { nav.navigate(Routes.SMB_BUFFER) }
            }

            item { SectionTitle(appText(R.string.data)) }
            item { SettingsRow(appText(R.string.backup), appText(R.string.cloud_backup_code_or_file)) { nav.navigate(Routes.BACKUP) } }
        }
    }
}

@Composable
internal fun BufferScreen(
    title: String,
    current: Int,
    options: List<Int>,
    description: String? = null,
    onSelect: (Int) -> Unit,
) {
    // Older settings or restored backups can contain a valid value outside the presets.
    val choices = if (current in 1..60 && current !in options) (options + current).sorted() else options
    val focusedValue = choices.minBy { kotlin.math.abs(it.toLong() - current) }
    val selectedFocus = remember { FocusRequester() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = (choices.indexOf(focusedValue) - 2).coerceAtLeast(0),
    )
    AutoFocus(selectedFocus)
    ScreenScaffold(title) {
        LazyColumn(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad()),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(2.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            if (description != null) {
                item { SectionTitle(description) }
            }
            items(choices) { seconds ->
                SettingsRow(
                    title = appText(R.string.label_1_s_s, seconds),
                    trailing = if (seconds == current) appText(R.string.selected_option) else "",
                    focusRequester = if (seconds == focusedValue) selectedFocus else null,
                ) { onSelect(seconds) }
            }
        }
    }
}

@Composable
internal fun SectionTitle(text: String) {
    Text(text, fontSize = 13.sp, color = TextDim, modifier = Modifier.padding(top = 10.dp))
}

@Composable
internal fun SettingsRow(
    title: String,
    subtitle: String = "",
    trailing: String = "",
    error: Boolean = false,
    busy: Boolean = false,
    focusRequester: FocusRequester? = null,
    checked: Boolean? = null,
    onClick: () -> Unit,
) {
    val tv = isTvDevice()
    val modifier = if (checked == null) Modifier else Modifier.semantics {
        role = Role.Checkbox
        toggleableState = ToggleableState(checked)
    }
    FocusRow(
        onClick = onClick,
        modifier = modifier,
        focusRequester = focusRequester,
        padding = PaddingValues(horizontal = 18.dp, vertical = 9.dp),
    ) { focused ->
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 17.sp,
                color = if (focused) Accent else TextMain,
                maxLines = if (tv && checked == null) 1 else Int.MAX_VALUE,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    subtitle,
                    fontSize = 12.sp,
                    maxLines = if (tv) 2 else Int.MAX_VALUE,
                    color = when {
                        error -> Live
                        busy -> Accent
                        else -> TextDim
                    },
                )
            }
        }
        if (trailing.isNotBlank()) Text(trailing, fontSize = 13.sp, color = TextDim)
        if (checked != null) {
            Checkbox(
                checked = checked,
                onCheckedChange = null,
                modifier = Modifier.padding(start = 12.dp),
                colors = CheckboxDefaults.colors(checkedColor = Accent, uncheckedColor = TextDim, checkmarkColor = Bg),
            )
        }
    }
}
