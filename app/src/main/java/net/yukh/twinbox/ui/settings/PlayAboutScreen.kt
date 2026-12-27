package net.yukh.twinbox.ui.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import net.yukh.twinbox.BuildConfig
import net.yukh.twinbox.R
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.theme.*
import net.yukh.twinbox.update.*
import java.text.DateFormat
import java.util.Date

internal const val PLAY_URL = "https://play.google.com/store/apps/details?id=net.yukh.twinbox"
internal const val SITE_URL = "https://twinbox.yukh.net/"

internal fun openListing(start: (Intent) -> Unit): Boolean {
    for (target in listOf("com.android.vending", null)) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(PLAY_URL)).setPackage(target)
        if (target == null) intent.addCategory(Intent.CATEGORY_BROWSABLE)
        try {
            start(intent)
            return true
        } catch (_: ActivityNotFoundException) {
            // Try the normal HTTPS handler next.
        } catch (_: SecurityException) {
            // Managed devices can disable an installed handler.
        }
    }
    return false
}

private enum class Action { SOURCE, CHECK, STORE, NEWS, PRIVACY, ARCHIVE, PERIOD, COPY, WEBSITE }

private val intervalNames = listOf(R.string.notice_hourly, R.string.notice_daily,
    R.string.notice_weekly, R.string.notice_manual)

@Composable
internal fun PlayAboutScreen(
    notice: ReleaseNotice?, checkRelease: suspend () -> NoticeCheck,
    notices: ReleaseNotices?, launchIntent: ((Intent) -> Unit)? = null,
) {
    val context = LocalContext.current
    val tv = isTvDevice()
    val scope = rememberCoroutineScope()
    val scroll = rememberScrollState()
    val last = notices?.lastSuccess?.collectAsStateWithLifecycle()?.value ?: 0L
    val period = notices?.frequency?.collectAsStateWithLifecycle()?.value ?: NOTICE_DAY
    val source = notices?.source?.collectAsStateWithLifecycle()?.value ?: NoticeSource.PUBLIC
    val focus = remember { Action.values().associateWith { FocusRequester() } }
    var selected by rememberSaveable { mutableStateOf(if (notice == null) Action.CHECK else Action.STORE) }
    var page by rememberSaveable { mutableStateOf<Action?>(null) }
    var qr by rememberSaveable { mutableStateOf<String?>(null) }
    var openingKey by remember { mutableStateOf<Key?>(null) }
    var checking by remember { mutableStateOf(false) }
    var feedback by remember { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(attempt, feedback) {
        if (feedback != 0) {
            delay(3000)
            feedback = 0
        }
    }

    BackHandler(enabled = page != null) { page = null }
    when (page) {
        Action.SOURCE -> {
            val publicLabel = stringResource(R.string.notice_public)
            val internalLabel = stringResource(R.string.notice_internal)
            // The key that opened the picker must not also activate its first row.
            return Box(Modifier.onPreviewKeyEvent { event ->
                if (openingKey != event.key) return@onPreviewKeyEvent false
                val freshPress = event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0
                if (freshPress || event.type == KeyEventType.KeyUp) openingKey = null
                !freshPress
            }) {
                ChoiceScreen(stringResource(R.string.notice_source), NoticeSource.entries, source,
                    { if (it == NoticeSource.INTERNAL) internalLabel else publicLabel }) {
                    feedback = 0
                    notices?.setSource(it)
                    page = null
                }
            }
        }
        Action.PRIVACY -> return PrivacyPolicyScreen()
        Action.NEWS -> return ReleaseReader(notice?.takeUnless { it.channel == "internal" }?.versionName ?: BuildConfig.VERSION_NAME)
        Action.ARCHIVE -> return ReleaseReader(null)
        Action.PERIOD -> {
            val names = intervalNames.map { stringResource(it) }
            return ChoiceScreen(stringResource(R.string.notice_period), ReleaseNotices.periods,
                period, { names[ReleaseNotices.periods.indexOf(it)] }) {
                notices?.setPeriod(it)
                page = null
            }
        }
        else -> Unit
    }

    qr?.let { return AboutQr(it) { qr = null } }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val ambient = LocalAmbient.current
    val missingStore = selected == Action.STORE && notice == null
    val target by rememberUpdatedState(if (missingStore) Action.CHECK else selected)
    // Keep the scroll state through subpages and external activities. Focus requests only
    // bring the row into view if it no longer fits after an update or a configuration change.
    LaunchedEffect(lifecycle, missingStore) {
        if (missingStore) selected = Action.CHECK
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (ambient?.sleeping != true && ambient?.restoring != true) {
                withFrameNanos { }
                focus.getValue(target).requestWhenReady()
            }
        }
    }

    ScreenScaffold(stringResource(R.string.about_app_title), showBack = true) {
        Column(Modifier.fillMaxSize().padding(horizontal = screenContentPad())) {
            // Keep the channel with the installed version when focus scrolls to Google Play.
            val version = stringResource(R.string.notice_installed, BuildConfig.VERSION_NAME)
            Text(buildAnnotatedString {
                append(version)
                if (source == NoticeSource.INTERNAL) {
                    withStyle(SpanStyle(color = Accent, fontSize = 13.sp)) { append("  INTERNAL") }
                }
            }, Modifier.padding(horizontal = 12.dp), color = TextMain, fontSize = 17.sp)
            Column(Modifier.fillMaxWidth().weight(1f).verticalScroll(scroll).padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Column(Modifier.padding(horizontal = 12.dp)) {
                    Text(if (last == 0L) stringResource(R.string.notice_never)
                        else stringResource(R.string.notice_last, DateFormat.getDateTimeInstance(
                            DateFormat.SHORT, DateFormat.SHORT, context.resources.configuration.locales[0]).format(Date(last))),
                        color = TextDim, fontSize = 14.sp)
                    if (notice != null) {
                        if (feedback != R.string.notice_found)
                            Text(stringResource(R.string.notice_available_version, notice.versionName), color = Accent)
                        notice.sizeBytes?.let {
                            Text(stringResource(R.string.notice_size, Formatter.formatFileSize(context, it)), color = TextDim)
                        }
                        if (notice.channel == "internal") Text(stringResource(R.string.notice_internal_hint), color = TextDim, fontSize = 13.sp)
                        if (notice.channel == "alpha") Text(stringResource(R.string.notice_alpha), color = TextDim, fontSize = 13.sp)
                    }
                    if (feedback == R.string.notice_found && notice != null) {
                        Text(stringResource(feedback, notice.versionName), color = Accent)
                    } else if (feedback != 0 && feedback != R.string.notice_found && feedback != R.string.notice_copied) {
                        Text(stringResource(feedback), color = if (feedback == R.string.notice_current) Accent else Live)
                    }
                }
                for (action in Action.entries) {
                    val label = when (action) {
                        Action.SOURCE -> continue
                        Action.CHECK -> stringResource(if (checking) R.string.notice_checking else R.string.about_check_updates)
                        Action.STORE -> if (notice != null) stringResource(R.string.notice_play) else continue
                        Action.NEWS -> stringResource(R.string.notice_history)
                        Action.PRIVACY -> stringResource(R.string.privacy_policy)
                        Action.ARCHIVE -> stringResource(R.string.notice_archive)
                        Action.PERIOD -> stringResource(R.string.notice_period) + " · " +
                            stringResource(intervalNames[ReleaseNotices.periods.indexOf(period)])
                        Action.COPY -> stringResource(if (feedback == R.string.notice_copied) feedback else R.string.notice_copy)
                        Action.WEBSITE -> stringResource(R.string.notice_website)
                    }
                    key(action) {
                        val hold: ((Key?) -> Unit)? = if (action == Action.CHECK && notices != null) {
                            { key ->
                                openingKey = key
                                selected = Action.CHECK
                                page = Action.SOURCE
                            }
                        } else null
                        AboutButton(label, focus.getValue(action), enabled = action != Action.CHECK || !checking,
                            onHold = hold) {
                            selected = action
                            when (action) {
                                Action.CHECK -> if (!checking) {
                                    checking = true
                                    feedback = 0
                                    attempt++
                                    scope.launch {
                                        try {
                                            feedback = when (checkRelease()) {
                                                NoticeCheck.CURRENT -> R.string.notice_current
                                                NoticeCheck.OFFLINE -> R.string.notice_offline
                                                NoticeCheck.FAILED -> R.string.notice_failed
                                                NoticeCheck.AVAILABLE -> R.string.notice_found
                                            }
                                        } finally { checking = false }
                                    }
                                }
                                Action.STORE -> if (!openListing(launchIntent ?: { context.startActivity(it) })) {
                                    if (tv) qr = PLAY_URL else {
                                        attempt++
                                        feedback = R.string.notice_open_failed
                                    }
                                }
                                Action.WEBSITE -> qr = SITE_URL
                                Action.COPY -> {
                                    val info = "Twinbox ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\n" +
                                        "${Build.MANUFACTURER} ${Build.MODEL}\nAndroid ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})"
                                    context.getSystemService(ClipboardManager::class.java)
                                        ?.setPrimaryClip(ClipData.newPlainText("Twinbox", info))
                                    attempt++
                                    feedback = R.string.notice_copied
                                }
                                else -> page = action
                            }
                        }
                    }
                }
            }
        }
    }
}

// Some remotes never send a long-press event. Time the hold even without key repeats.
@Composable
private fun Modifier.holdOk(onHold: (Key?) -> Unit, click: () -> Unit): Modifier {
    val timeout = LocalViewConfiguration.current.longPressTimeoutMillis
    var pressed by remember { mutableStateOf<Key?>(null) }
    val hold by rememberUpdatedState(onHold)
    LaunchedEffect(pressed) {
        val key = pressed ?: return@LaunchedEffect
        delay(timeout)
        if (pressed == key) {
            pressed = null
            hold(key)
        }
    }
    return onFocusChanged { if (!it.hasFocus) pressed = null }.onPreviewKeyEvent { event ->
        val key = event.key
        if (key != Key.DirectionCenter && key != Key.Enter && key != Key.NumPadEnter) {
            return@onPreviewKeyEvent false
        }
        val native = event.nativeKeyEvent
        if (event.type == KeyEventType.KeyDown && native.repeatCount == 0) pressed = key
        if (event.type == KeyEventType.KeyUp && pressed == key) {
            pressed = null
            if (!native.isCanceled) {
                if (native.eventTime - native.downTime >= timeout) hold(null) else click()
            }
        }
        true
    }
}

@Composable
internal fun AboutButton(
    label: String, focus: FocusRequester, enabled: Boolean = true,
    compact: Boolean = false, onHold: ((Key?) -> Unit)? = null, click: () -> Unit,
) {
    val twoLines = with(LocalDensity.current) { 42.sp.toDp() }
    val bounds = if (compact) Modifier.widthIn(max = 144.dp).heightIn(min = 48.dp)
        else Modifier.heightIn(min = twoLines + 14.dp)
    val button = if (onHold != null && enabled) bounds.holdOk(onHold, click) else bounds
    FocusRow(
        onClick = { if (enabled) click() }, focusRequester = focus,
        onLongClick = if (onHold == null) null else ({ if (enabled) onHold(null) }),
        modifier = button.semantics { if (!enabled) disabled() },
        padding = PaddingValues(horizontal = 14.dp, vertical = 7.dp),
    ) { focused ->
        Text(label, Modifier.fillMaxWidth(), fontSize = 16.sp, lineHeight = 21.sp, softWrap = true,
            textAlign = if (compact) TextAlign.Center else TextAlign.Start,
            color = if (!enabled) TextDim else if (focused) Accent else TextMain)
    }
}
