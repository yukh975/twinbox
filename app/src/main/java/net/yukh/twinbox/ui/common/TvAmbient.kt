@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package net.yukh.twinbox.ui.common

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.Window
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.withResumed

internal val LocalAmbient = staticCompositionLocalOf<TvAmbient?> { null }

internal class WakeTarget(val view: View) {
    val focus = FocusRequester()
    val visibility = BringIntoViewRequester()
    var layout: LayoutCoordinates? = null
    var focused = false
    var edit: (() -> Unit)? = null
    val center: Offset? get() = layout?.takeIf { it.isAttached }?.let {
        it.positionInWindow() + Offset(it.size.width / 2f, it.size.height / 2f)
    }
}

/** Activity-scoped. Only a real system dream should suppress keys or replay focus. */
internal class TvAmbient(
    private val playEffect: ((View, Int) -> Unit)? = null,
) : BroadcastReceiver() {
    private val navigation = NavigationSound()
    private var silentScreens = 0
    private var soundEnabled = false
    private var tick: NavigationTick? = null

    fun enableSounds(enabled: Boolean) {
        if (soundEnabled == enabled) return
        soundEnabled = enabled
        cancelNavigation()
        tick?.close()
        tick = if (enabled && playEffect == null) NavigationTick() else null
    }

    fun enterViewer() {
        cancelNavigation()
        silentScreens++
    }

    fun leaveViewer() {
        silentScreens--
    }

    val keys = WakeKeys()
    var sleeping by mutableStateOf(false)
        private set
    var restoring by mutableStateOf(false)
        private set
    private val targets = linkedSetOf<WakeTarget>()
    private var last: WakeTarget? = null
    private var saved: WakeTarget? = null
    private var point: Offset? = null
    private var resumeEditing: (() -> Unit)? = null

    fun register(context: Context) {
        val filter = IntentFilter(Intent.ACTION_DREAMING_STARTED).apply { addAction(Intent.ACTION_DREAMING_STOPPED) }
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }

    fun consume(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (keys.consume(event.downTime, down && event.repeatCount == 0)) return true
        if (down && soundEnabled && silentScreens == 0 && !sleeping && !restoring) {
            val source = last?.takeIf { it.focused && it.view.hasWindowFocus() }
            navigation.press(event.keyCode, source?.view?.windowToken, event.eventTime)
        }
        return false
    }

    private fun moved(view: View) {
        val effect = navigation.moved(view.windowToken, SystemClock.uptimeMillis()) ?: return
        if (!soundEnabled || silentScreens != 0 || sleeping || restoring || !view.hasWindowFocus()) return
        if (playEffect != null) playEffect(view, effect) else playNavigationSound(view, effect, tick)
    }

    fun cancelNavigation() = navigation.clear()

    fun attach(target: WakeTarget) { targets.add(target) }
    fun detach(target: WakeTarget) {
        targets.remove(target)
        if (last === target) last = null
    }
    fun selected(target: WakeTarget) {
        if (sleeping || restoring) return
        if (last !== target) moved(target.view)
        last = target
    }

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_DREAMING_STARTED -> {
                if (sleeping) return
                cancelNavigation()
                keys.start()
                sleeping = true
                restoring = false
                saved = targets.lastOrNull { it.focused && it.view.hasWindowFocus() } ?: last
                point = saved?.center
                resumeEditing = saved?.edit
            }
            Intent.ACTION_DREAMING_STOPPED -> {
                if (!sleeping) return
                keys.stop(SystemClock.uptimeMillis())
                restoring = true
                sleeping = false
            }
        }
    }

    suspend fun restore() {
        val original = saved
        try {
            if (original == null) return
            val origin = point
            // Do not change the scroll offset if Android preserved the focused target.
            val candidates = targets.filter { it.view === original.view && it.center != null }
                .sortedBy { if (it === original) -1f else (it.center!! - (origin ?: Offset.Zero)).getDistanceSquared() }
            for (candidate in candidates) {
                if (!candidate.focused) runCatching { candidate.focus.requestFocus() }
                if (!candidate.focused) continue
                last = candidate
                if (original === candidate) resumeEditing?.invoke()
                if (candidate.layout?.isAttached == true) candidate.visibility.bringIntoView()
                break
            }
        } finally {
            if (!sleeping) {
                saved = null
                point = null
                resumeEditing = null
                restoring = false
            }
        }
    }
}

@Composable
internal fun TvAmbientHost(ambient: TvAmbient?, navigationSounds: Boolean = true, content: @Composable () -> Unit) {
    if (ambient == null) { content(); return }
    LifecycleStartEffect(ambient, navigationSounds) {
        ambient.enableSounds(navigationSounds)
        onStopOrDispose { ambient.enableSounds(false) }
    }
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(ambient, ambient.restoring) {
        if (ambient.restoring) {
            lifecycle.withResumed { }
            withFrameNanos { }
            withFrameNanos { }
            ambient.restore()
        }
    }
    CompositionLocalProvider(LocalAmbient provides ambient, content = content)
}

/** Covers the whole viewer, including its dialogs and controls, until it leaves composition. */
@Composable
internal fun SilenceNavigation() {
    val ambient = LocalAmbient.current ?: return
    DisposableEffect(ambient) {
        ambient.enterViewer()
        onDispose { ambient.leaveViewer() }
    }
}

// A Compose dialog owns a separate window. Key events there bypass Activity.dispatchKeyEvent.
@Composable
internal fun AmbientDialogKeys() {
    val ambient = LocalAmbient.current ?: return
    val window = (LocalView.current.parent as? DialogWindowProvider)?.window ?: return
    DisposableEffect(window, ambient) {
        val delegate = window.callback
        val callback = object : Window.Callback by delegate {
            override fun dispatchKeyEvent(event: KeyEvent) =
                ambient.consume(event) || delegate.dispatchKeyEvent(event)
        }
        window.callback = callback
        onDispose { if (window.callback === callback) window.callback = delegate }
    }
}

internal fun Modifier.wakeFocus(edit: (() -> Unit)? = null): Modifier = composed {
    val ambient = LocalAmbient.current ?: return@composed this
    val view = LocalView.current
    val item = remember(view) { WakeTarget(view) }
    SideEffect { item.edit = edit }
    DisposableEffect(item, ambient) {
        ambient.attach(item)
        onDispose { ambient.detach(item) }
    }
    this.focusRequester(item.focus).bringIntoViewRequester(item.visibility)
        .onGloballyPositioned { item.layout = it }
        .onFocusChanged {
            item.focused = it.isFocused
            if (it.isFocused) ambient.selected(item)
        }
}
