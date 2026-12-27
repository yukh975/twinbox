package net.yukh.twinbox.ui.photos

import android.graphics.Bitmap
import android.text.format.DateFormat
import android.view.KeyEvent as AndroidKey
import kotlinx.coroutines.flow.collectLatest
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.*
import androidx.compose.ui.unit.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.net.SmbProxy
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.SettingsRow
import net.yukh.twinbox.ui.theme.*
import java.util.Date

private val shade = Color.Black.copy(alpha = .68f)
private fun PhotoCorner.alignment() = when (this) {
    PhotoCorner.TOP_LEFT -> Alignment.TopStart
    PhotoCorner.TOP_RIGHT -> Alignment.TopEnd
    PhotoCorner.BOTTOM_LEFT -> Alignment.BottomStart
    PhotoCorner.BOTTOM_RIGHT -> Alignment.BottomEnd
}

private class Transform {
    var zoom by mutableFloatStateOf(1f)
    var pan by mutableStateOf(Offset.Zero)
    var rotation by mutableIntStateOf(0)
    fun adjust(factor: Float, delta: Offset, size: IntSize) {
        zoom = (zoom * factor).coerceIn(1f, 8f)
        val x = size.width * (zoom - 1f) / 2f
        val y = size.height * (zoom - 1f) / 2f
        pan = Offset((pan.x + delta.x).coerceIn(-x, x), (pan.y + delta.y).coerceIn(-y, y))
    }
}

@Composable
internal fun PhotoViewer(repo: AppRepo, proxy: SmbProxy, request: PhotoRequest,
                         store: PhotoStore = repo.photoStore, temporary: List<PhotoFile>? = null,
                         onDisplayed: (PhotoRef) -> Unit = {},
                         exit: () -> Unit) {
    val state = remember(request) { repo.state.value }
    val p = state.photos
    var show by remember { mutableStateOf(request.show) }
    var repeatAll by remember(request) { mutableStateOf(p.repeat) }
    var shuffle by remember(request) { mutableStateOf(p.shuffle) }
    var recursive by remember { mutableStateOf(request.recursive) }
    var start by remember { mutableStateOf(request.start) }
    var menu by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf(false) }
    val active = LocalLifecycleOwner.current.lifecycle.currentStateAsState().value.isAtLeast(Lifecycle.State.RESUMED)
    val ambient = LocalAmbient.current
    val foreground = active && ambient?.sleeping != true
    var initiated by remember(request) { mutableStateOf(!request.automatic) }
    val playing = show && !paused && foreground && menu.isEmpty()
    val view = LocalView.current
    val context = LocalContext.current
    val tv = isTvDevice()
    val focus = remember { FocusRequester() }
    val finish by rememberUpdatedState(exit)
    var retry by remember { mutableIntStateOf(0) }
    val deck = remember(show, recursive, retry) { mutableStateOf<SlideDeck<PhotoFile>?>(null) }
    var frame by remember { mutableStateOf<PhotoFrame?>(null) }
    var prefetch by remember(deck) { mutableStateOf<PhotoFrame?>(null) }
    var failed by remember(deck) { mutableStateOf(false) }
    var step by remember(deck) { mutableIntStateOf(0) }
    var direction by remember(deck) { mutableIntStateOf(1) }
    var ready by remember(deck) { mutableStateOf(false) }
    var position by remember(deck) { mutableIntStateOf(0) }
    val transform = remember(frame) { Transform() }
    val metrics = LocalConfiguration.current
    val size = with(LocalDensity.current) { IntSize(metrics.screenWidthDp.dp.roundToPx(), metrics.screenHeightDp.dp.roundToPx()) }
    val running = playing && ready
    fun move(by: Int, automatic: Boolean = false) {
        val d = deck.value ?: return
        if (d.next(by, true) == null) {
            if (automatic) finish()
            return
        }
        direction = by
        ready = false
        step++
    }
    fun tap() {
        if (show) {
            paused = !paused
            if (!paused) initiated = true
        } else menu = "controls"
    }
    fun startShow(deep: Boolean, shuffled: Boolean) {
        initiated = true
        shuffle = shuffled
        start = frame?.file?.ref
        recursive = deep
        show = true
        paused = false
        menu = ""
    }
    BackHandler {
        when {
            menu.isNotEmpty() -> menu = ""
            info -> info = false
            transform.zoom > 1 -> transform.adjust(0f, Offset.Zero, size)
            else -> finish()
        }
    }
    LaunchedEffect(menu, failed) { if (menu.isEmpty() && !failed) focus.requestWhenReady() }
    val awake = keepPresentationAwake(foreground, !tv || initiated, playing && frame != null && !failed)
    DisposableEffect(view, awake) {
        val previous = view.keepScreenOn
        if (awake) view.keepScreenOn = true
        onDispose { if (awake) view.keepScreenOn = previous }
    }
    LaunchedEffect(deck) {
        val album = request.albumId?.let { id -> state.photoAlbums.find { it.id == id }?.photos.orEmpty() }
        val files = temporary ?: store.collect(state, request.folder, album, show && recursive)
        if (files.isEmpty()) { failed = true; return@LaunchedEffect }
        val last = request.folder?.let { state.lastPhotos[it.key] }
        val first = files.find { it.ref == start } ?: files.find { it.item.path == last }
        deck.value = SlideDeck(files, first, show && shuffle, !show || repeatAll)
    }
    LaunchedEffect(deck.value, step, size, active) {
        val d = deck.value ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        var target = d.current
        while (target != null) {
            val file = target
            val result = prefetch?.takeIf { it.file == file } ?: frame?.takeIf { it.file == file } ?: store.load(file, size.width, size.height)
            ensureActive()
            if (result != null) {
                prefetch = null
                frame = result
                position = d.position
                ready = true
                onDisplayed(file.ref)
                if (temporary == null) withContext(Dispatchers.IO) { repo.rememberPhoto(file.ref) }
                var next = d.next()
                while (next != null && next != file) {
                    val prepared = store.load(next, size.width, size.height)
                    ensureActive()
                    if (prepared != null) { prefetch = prepared; break }
                    d.reject(next)
                    next = d.next()
                }
                return@LaunchedEffect
            }
            d.reject(file)
            target = d.next(direction, true)
        }
        if (frame != null && show) finish() else failed = true
    }
    LaunchedEffect(running, step, frame) {
        if (running) { delay(p.interval * 1000L); move(1, true) }
    }
    LaunchedEffect(show, p.timerMinutes) {
        if (!show || p.timerMinutes <= 0) return@LaunchedEffect
        var left = p.timerMinutes * 60_000L
        // A paused frame must still be there when the user wakes the TV.
        snapshotFlow { !paused && menu.isEmpty() && ambient?.sleeping != true }.collectLatest { count ->
            if (count) {
                val since = android.os.SystemClock.elapsedRealtime()
                try { delay(left); finish() }
                finally { left -= android.os.SystemClock.elapsedRealtime() - since }
            }
        }
    }
    if (show && p.music != null && !failed && frame != null) SlideMusic(repo, state, proxy, p.music, playing)
    val animation = remember(frame, step) { Animatable(0f) }
    LaunchedEffect(animation, running) {
        if (running && p.kenBurns) animation.animateTo(1f,
            tween(((1f - animation.value) * p.interval * 1000).toInt(), easing = LinearEasing))
    }
    val navigation = Modifier.wakeFocus().focusRequester(focus).onPreviewKeyEvent { e ->
        if (failed) return@onPreviewKeyEvent false
        val key = e.nativeKeyEvent.keyCode
        if (key == AndroidKey.KEYCODE_BACK) return@onPreviewKeyEvent false
        if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
        val delta = when (key) {
            AndroidKey.KEYCODE_DPAD_LEFT -> Offset(1f, 0f)
            AndroidKey.KEYCODE_DPAD_RIGHT -> Offset(-1f, 0f)
            AndroidKey.KEYCODE_DPAD_UP -> Offset(0f, 1f)
            AndroidKey.KEYCODE_DPAD_DOWN -> Offset(0f, -1f)
            else -> null
        }
        when {
            delta != null && transform.zoom > 1 -> transform.adjust(1f, delta * (size.width / 10f), size)
            e.nativeKeyEvent.repeatCount > 0 -> Unit
            delta != null && delta.x != 0f -> move(-delta.x.toInt())
            delta != null || key == AndroidKey.KEYCODE_MENU -> menu = "controls"
            key == AndroidKey.KEYCODE_INFO -> info = !info
            key == AndroidKey.KEYCODE_DPAD_CENTER || key == AndroidKey.KEYCODE_ENTER ||
                key == AndroidKey.KEYCODE_NUMPAD_ENTER || key == AndroidKey.KEYCODE_MEDIA_PLAY_PAUSE -> tap()
            key == AndroidKey.KEYCODE_ZOOM_IN -> transform.adjust(2f, Offset.Zero, size)
            key == AndroidKey.KEYCODE_ZOOM_OUT -> transform.adjust(.5f, Offset.Zero, size)
            else -> return@onPreviewKeyEvent false
        }
        true
    }.focusable()
    Box(Modifier.fillMaxSize().background(if (p.background == PhotoBackground.WHITE) Color.White else Color.Black)
        .then(navigation)) {
        val current = frame
        if (current != null && !failed) {
            val swipe = with(LocalDensity.current) { 48.dp.toPx() }
            val latestMove by rememberUpdatedState<(Int) -> Unit>({ move(it) })
            // Keep the tap detector alive across an automatic slide change.
            Box(Modifier.fillMaxSize().pointerInput(show) {
                detectTapGestures(onTap = { tap() }, onLongPress = { menu = "controls" },
                    onDoubleTap = { finish() })
            }.pointerInput(transform) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var dx = 0f
                    var multi = false
                    var panning = false
                    var movement = Offset.Zero
                    do {
                        val event = awaitPointerEvent()
                        if (event.changes.size > 1) multi = true
                        val pan = event.calculatePan()
                        // On a zoomed photo a still finger can still be a tap.
                        movement += pan
                        if (transform.zoom > 1f && movement.getDistance() > viewConfiguration.touchSlop) panning = true
                        if (multi || panning) {
                            transform.adjust(event.calculateZoom(), pan, size)
                            event.changes.forEach { it.consume() }
                        } else {
                            dx += pan.x
                            if (kotlin.math.abs(dx) >= swipe) event.changes.forEach { it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                    if (!multi && transform.zoom == 1f && kotlin.math.abs(dx) >= swipe) latestMove(if (dx > 0) -1 else 1)
                }
            }) {
                AnimatedContent(current, modifier = Modifier.fillMaxSize(), label = "photo",
                    transitionSpec = {
                        val ms = p.durationMs
                        when (if (show) p.transition else PhotoTransition.NONE) {
                            PhotoTransition.NONE -> EnterTransition.None togetherWith ExitTransition.None
                            PhotoTransition.FADE -> fadeIn(tween(ms)) togetherWith fadeOut(tween(ms))
                            PhotoTransition.SLIDE -> slideInHorizontally(tween(ms)) { it * direction } togetherWith
                                slideOutHorizontally(tween(ms)) { -it * direction }
                        }
                    }) { picture ->
                    Picture(picture, p, transform, animation)
                }
            }
            val label = buildList {
                if (p.filename) add(current.file.item.name)
                if (p.counter && position > 0) add("$position / ${deck.value?.size}")
                if (p.date) current.taken?.let { add(it.substringBefore(' ')) }
            }
            if (label.isNotEmpty()) Text(label.joinToString("  ·  "), Modifier.align(Alignment.BottomCenter)
                .padding(16.dp).background(shade).padding(6.dp), color = Color.White)
            if (info) {
                val details = listOfNotNull(current.file.item.name, "${current.width} × ${current.height}",
                    current.file.item.size.takeIf { it > 0 }?.let { android.text.format.Formatter.formatFileSize(context, it) },
                    current.taken, current.camera)
                Text(details.joinToString("\n"), Modifier.align(Alignment.Center).padding(24.dp)
                    .background(shade).padding(16.dp), color = Color.White)
            }
            if (show && p.clock) {
                var now by remember { mutableStateOf(Date()) }
                LaunchedEffect(active) { while (active) { now = Date(); delay(10000) } }
                Text(DateFormat.getTimeFormat(context).format(now),
                    Modifier.align(if (p.pauseIcon && p.corner == PhotoCorner.TOP_LEFT) Alignment.TopEnd else Alignment.TopStart)
                        .padding(18.dp).background(shade).padding(6.dp), color = Color.White, fontSize = 20.sp)
            }
            if (!tv && (!show || paused)) {
                Row(Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.safeDrawing)
                    .padding(8.dp).background(shade, RoundedCornerShape(20.dp))) {
                    IconButton(onClick = { finish() }) { Icon(Icons.Filled.Close, appText(R.string.close), tint = Color.White) }
                    IconButton(onClick = { info = !info }) { Icon(Icons.Filled.Info, appText(R.string.ph_info), tint = Color.White) }
                    IconButton(onClick = { menu = "controls" }) { Icon(Icons.Filled.MoreVert, appText(R.string.ph_photos), tint = Color.White) }
                }
            }
            if (show && paused && p.pauseIcon) {
                Icon(Icons.Filled.Pause, appText(R.string.pause), Modifier.align(p.corner.alignment())
                    .windowInsetsPadding(WindowInsets.safeDrawing).padding(18.dp).size(34.dp)
                    .background(shade, RoundedCornerShape(7.dp)).padding(5.dp), tint = Color.White.copy(alpha = .88f))
            }
        }
        if (failed) {
            val back = remember { FocusRequester() }
            AutoFocus(back)
            Column(Modifier.align(Alignment.Center).background(shade).padding(18.dp)) {
                Text(appText(R.string.ph_empty), color = Color.White)
                PillButton(appText(R.string.retry), { retry++ }, focusRequester = back)
                PillButton(appText(R.string.back_164), { finish() })
            }
        } else if (!ready) CircularProgressIndicator(Modifier.align(Alignment.Center), color = Accent)
    }
    val close = { menu = "" }
    when (menu) {
        "controls" -> PhotoDialog(appText(R.string.ph_photos), close) { first ->
            SettingsRow(appText(if (show) R.string.ph_stop else R.string.ph_show), focusRequester = first) {
                if (show) {
                    start = frame?.file?.ref
                    show = false
                    paused = false
                    close()
                } else menu = "start"
            }
            if (show) {
                fun changeOrder(shuffled: Boolean, looping: Boolean) {
                    shuffle = shuffled
                    repeatAll = looping
                    repo.setPhotos(repo.state.value.photos.copy(shuffle = shuffled, repeat = looping))
                    prefetch = null
                    deck.value?.let { deck.value = it.reordered(shuffled, frame?.file ?: it.current, looping) }
                    close()
                }
                SlideOrderRow(shuffle) { changeOrder(it, repeatAll) }
                SettingsRow(appText(R.string.ph_repeat), checked = repeatAll) { changeOrder(shuffle, !repeatAll) }
            }
            SettingsRow(appText(R.string.ph_info)) { info = !info; close() }
            SettingsRow(appText(R.string.ph_zoom_in)) { transform.adjust(2f, Offset.Zero, size); close() }
            SettingsRow(appText(R.string.ph_zoom_out)) { transform.adjust(.5f, Offset.Zero, size); close() }
            SettingsRow(appText(R.string.ph_rotate)) { transform.rotation = (transform.rotation + 90) % 360; close() }
            if (frame != null && temporary == null) SettingsRow(appText(R.string.ph_albums)) { menu = "albums" }
            PillButton(appText(R.string.close), { finish() })
        }
        "start" -> StartShow(repo, if (request.albumId == null && temporary == null) p.recursive else null, close, ::startShow)
        "albums" -> Albums(repo, frame?.file?.ref, close) {}
    }
}

@Composable
private fun Picture(frame: PhotoFrame, p: PhotoSettings, transform: Transform, motion: Animatable<Float, *>) {
    val image = frame.image.asImageBitmap()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (p.background == PhotoBackground.BLUR) {
            val blurred = remember(frame) {
                val factor = 24f / maxOf(frame.image.width, frame.image.height)
                Bitmap.createScaledBitmap(frame.image, maxOf(1, (frame.image.width * factor).toInt()),
                    maxOf(1, (frame.image.height * factor).toInt()), true).asImageBitmap()
            }
            Image(blurred, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        val vertical = transform.rotation % 180 != 0
        val width = if (vertical) maxHeight else maxWidth
        val height = if (vertical) maxWidth else maxHeight
        val original = object : ContentScale {
            override fun computeScaleFactor(srcSize: androidx.compose.ui.geometry.Size, dstSize: androidx.compose.ui.geometry.Size) =
                androidx.compose.ui.layout.ScaleFactor(frame.width.toFloat() / frame.image.width, frame.height.toFloat() / frame.image.height)
        }
        Image(image, null, Modifier.requiredSize(width, height).graphicsLayer {
            rotationZ = transform.rotation.toFloat()
            val k = motion.value
            scaleX = transform.zoom * (1f + .12f * k)
            scaleY = scaleX
            translationX = transform.pan.x + size.width * .035f * k
            translationY = transform.pan.y - size.height * .025f * k
        }, contentScale = when (p.scale) {
            VideoViewMode.FIT -> ContentScale.Fit
            VideoViewMode.STRETCH -> ContentScale.FillBounds
            VideoViewMode.ORIGINAL -> original
        })
    }
}
