package net.yukh.twinbox.ui.photos

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.*
import net.yukh.twinbox.ui.theme.*

private data class Options(val title: String, val labels: List<String>, val selected: Int, val apply: (Int) -> Unit)

@Composable
internal fun PhotoSettingsScreen(repo: AppRepo, open: (PhotoRequest) -> Unit) {
    val state by repo.state.collectAsStateWithLifecycle()
    val p = state.photos
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    var dialog by remember { mutableStateOf("") }
    var options by remember { mutableStateOf<Options?>(null) }
    var cleared by remember { mutableStateOf(false) }
    AutoFocus(focus)
    LaunchedEffect(p.cacheMb) { withContext(Dispatchers.IO) { repo.photoStore.trim(p.cacheMb) } }
    LaunchedEffect(cleared) { if (cleared) { kotlinx.coroutines.delay(3000); cleared = false } }
    fun name(ref: PhotoRef?) = ref?.let { folder ->
        state.shares.find { it.id == folder.shareId }?.let { it.location + "/" + folder.path }
    } ?: appText(R.string.off)
    @Composable fun flag(id: Int, value: Boolean, set: (Boolean) -> PhotoSettings) {
        SettingsRow(appText(id), checked = value) { repo.setPhotos(set(!value)) }
    }
    @Composable fun <T> choice(id: Int, values: List<T>, selected: T, label: (T) -> String,
                              enabled: Boolean = true, first: Boolean = false, set: (T) -> PhotoSettings) {
        val title = appText(id)
        if (enabled) {
            SettingsRow(title, label(selected), focusRequester = focus.takeIf { first }) {
                options = Options(title, values.map(label), values.indexOf(selected).coerceAtLeast(0)) {
                    repo.setPhotos(set(values[it]))
                }
            }
        } else Text(title + " · " + label(selected),
            Modifier.fillMaxWidth().semantics { disabled() }.padding(18.dp), color = TextDim)
    }
    ScreenScaffold(appText(R.string.ph_settings), showBack = true) {
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = screenContentPad()), contentPadding = PaddingValues(bottom = 48.dp)) {
            item { choice(R.string.ph_scale, VideoViewMode.entries, p.scale, ::videoViewModeLabel, first = true) { p.copy(scale = it) } }
            item { choice(R.string.ph_background, PhotoBackground.entries, p.background, {
                appText(when (it) {
                    PhotoBackground.BLACK -> R.string.ph_black
                    PhotoBackground.WHITE -> R.string.ph_white
                    PhotoBackground.BLUR -> R.string.ph_blur
                })
            }) { p.copy(background = it) } }
            item { flag(R.string.ph_filename, p.filename) { p.copy(filename = it) } }
            item { flag(R.string.ph_counter, p.counter) { p.copy(counter = it) } }
            item { choice(R.string.photo_opacity, listOf(25, 50, 75, 100), p.labelOpacity,
                { "$it%" }) { p.copy(labelOpacity = it) } }
            item { choice(R.string.photo_timeout, listOf(0, 2, 3, 5, 10, 15), p.labelTimeout,
                { if (it == 0) appText(R.string.off) else appText(R.string.label_1_s_s, it) }) { p.copy(labelTimeout = it) } }
            item { flag(R.string.ph_datetime, p.date) { p.copy(date = it) } }
            item { flag(R.string.photo_location, p.location) { p.copy(location = it) } }
            item { flag(R.string.ph_grid, p.grid) { p.copy(grid = it) } }
            item { choice(R.string.ph_position, listOf(true, false), p.rememberPhotoPosition, {
                appText(if (it) R.string.ph_remember else R.string.ph_from_start)
            }) { p.copy(rememberPhotoPosition = it) } }
            item { choice(R.string.ph_order, PhotoOrder.entries, p.order, {
                appText(when (it) {
                    PhotoOrder.NAME -> R.string.ph_filename
                    PhotoOrder.TAKEN -> R.string.ph_date
                    PhotoOrder.MODIFIED -> R.string.ph_modified
                })
            }) { p.copy(order = it) } }
            item { choice(R.string.ph_cache, listOf(0, 8, 16, 32, 64, 128, 256), p.cacheMb,
                { if (it == 0) appText(R.string.off) else appText(R.string.ph_mb, it) }) { p.copy(cacheMb = it) } }
            item { SettingsRow(appText(R.string.ph_clear), if (cleared) appText(R.string.ph_cleared) else "") {
                scope.launch { withContext(Dispatchers.IO) { repo.photoStore.clear() }; cleared = true }
            } }
            item { SectionTitle(appText(R.string.ph_show)) }
            item { flag(R.string.ph_recursive, p.recursive) { p.copy(recursive = it) } }
            item { choice(R.string.ph_interval, listOf(2, 3, 5, 10, 15, 30, 60, 120, 300), p.interval,
                { appText(R.string.label_1_s_s, it) }) { p.copy(interval = it) } }
            item { choice(R.string.ph_transition, PhotoTransition.entries, p.transition, {
                appText(when (it) {
                    PhotoTransition.RANDOM -> R.string.transition_mix
                    PhotoTransition.NONE -> R.string.off
                    PhotoTransition.FADE -> R.string.ph_fade
                    PhotoTransition.SLIDE -> R.string.ph_slide
                })
            }) { p.copy(transition = it) } }
            item { choice(R.string.ph_duration, listOf(200, 350, 500, 750, 1000, 1500), p.durationMs,
                { appText(R.string.ph_ms, it) }, p.transition != PhotoTransition.NONE) { p.copy(durationMs = it) } }
            item { flag(R.string.ph_ken, p.kenBurns) { p.copy(kenBurns = it) } }
            item { flag(R.string.ph_shuffle, p.shuffle) { p.copy(shuffle = it) } }
            item { flag(R.string.slide_video, p.includeClips) { p.copy(includeClips = it) } }
            if (p.includeClips) item { flag(R.string.slide_audio, p.clipSound) { p.copy(clipSound = it) } }
            item { flag(R.string.ph_repeat, p.repeat) { p.copy(repeat = it) } }
            item { flag(R.string.ph_pause_icon, p.pauseIcon) { p.copy(pauseIcon = it) } }
            item { choice(R.string.ph_corner, PhotoCorner.entries, p.corner, {
                appText(when (it) {
                    PhotoCorner.TOP_LEFT -> R.string.ph_tl
                    PhotoCorner.TOP_RIGHT -> R.string.ph_tr
                    PhotoCorner.BOTTOM_LEFT -> R.string.ph_bl
                    PhotoCorner.BOTTOM_RIGHT -> R.string.ph_br
                })
            }, p.pauseIcon) { p.copy(corner = it) } }
            item { SettingsRow(appText(R.string.ph_music), name(p.music)) { dialog = "music" } }
            item { choice(R.string.ph_volume, (0..100 step 10).toList(), p.volume, { "$it%" }) { p.copy(volume = it) } }
            item { choice(R.string.ph_timer, listOf(0, 5, 15, 30, 60, 90, 120, 180), p.timerMinutes,
                { if (it == 0) appText(R.string.off) else appText(R.string.ph_min, it) }) { p.copy(timerMinutes = it) } }
            item { SectionTitle(appText(R.string.ph_frame)) }
            item { SettingsRow(appText(R.string.ph_frame_folder), name(p.frame)) { dialog = "frame" } }
            item { SettingsRow(appText(R.string.ph_auto), appText(R.string.ph_auto_hint), checked = p.autoFrame) {
                if (p.frame == null) dialog = "auto" else repo.setPhotos(p.copy(autoFrame = !p.autoFrame))
            } }
            item { flag(R.string.ph_frame_shuffle, p.frameShuffle) { p.copy(frameShuffle = it) } }
            item { flag(R.string.ph_clock, p.clock) { p.copy(clock = it) } }
            item { SettingsRow(appText(R.string.ph_albums), appText(R.string.ph_album_help)) { dialog = "albums" } }
            item { GroupReset(repo, SettingsGroup.PHOTOS, appText(R.string.ph_settings)) }
        }
    }
    options?.let { o ->
        PhotoDialog(o.title, { options = null }) { selected ->
            o.labels.forEachIndexed { idx, text ->
                SettingsRow(text, trailing = if (idx == o.selected) "✓" else "",
                    focusRequester = selected.takeIf { idx == o.selected }) { o.apply(idx); options = null }
            }
        }
    }
    when (dialog) {
        "frame", "auto", "music" -> FolderPicker(repo, state, { dialog = "" }) { folder ->
            repo.setPhotos(if (dialog == "music") p.copy(music = folder)
                else p.copy(frame = folder, autoFrame = folder != null && (p.autoFrame || dialog == "auto")))
            dialog = ""
        }
        "albums" -> Albums(repo, close = { dialog = "" }, open = open)
    }
}
