package net.yukh.twinbox.ui.common

import android.app.UiModeManager
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import kotlinx.coroutines.delay
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.ripple.RippleAlpha
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RippleConfiguration
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Фокус под пульт Android TV — перенесено из panel/homepanel (проверено на ТВ).
 *
 * Суть: НЕ сочинять свои цепочки focusable()+clickable()+focusRequester() —
 * брать Material-компоненты/clickable, а сверху навешивать рамку фокуса
 * (tvFocusRing), где onFocusChanged смотрит isFocused И hasFocus. Плюс на ТВ
 * отключать невидимую 48dp-зону «под палец» (TvFocusTheme): пальцем там не
 * жмут, а рамка фокуса рисовалась по этой невидимой зоне с зазором.
 */

/** Телевизор ли это: режим интерфейса TV, leanback или нет тачскрина. */
@Composable
fun isTvDevice(): Boolean {
    val ctx = LocalContext.current
    return remember(ctx) { isTvContext(ctx) }
}

fun isTvContext(ctx: Context): Boolean {
    val ui = ctx.getSystemService(UiModeManager::class.java)
    val pm = ctx.packageManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        !pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)
}

/**
 * Рамка вокруг элемента, на котором стоит фокус пульта. Штатная подсветка
 * Material на экране ТВ почти не видна — поэтому рамка рисуем сами.
 * onFocusChanged смотрит `isFocused || hasFocus`: пока фокус «внутри» карточки,
 * её рамка тоже горит — видно, где ты.
 */
fun Modifier.tvFocusRing(shape: Shape, enabled: Boolean = true, color: Color? = null): Modifier = composed {
    if (!isTvDevice()) return@composed this
    var focused by remember { mutableStateOf(false) }
    val accent = color ?: MaterialTheme.colorScheme.primary
    // Рамка 3dp — видно с дивана, но не «жирно»; пока фокус «внутри»
    // карточки, её рамка тоже горит (hasFocus).
    this.wakeFocus().onFocusChanged { focused = it.isFocused || it.hasFocus }
        .border(if (focused) 3.dp else 1.dp, if (focused) accent else Color.Transparent, shape)
}

/**
 * Кликабельная карточка/плитка под пульт: выбирается целиком, OK — действие.
 * Без ripple (indication=null) — на ТВ ripple не виден и только мутит рамку.
 */
fun Modifier.tvClickable(
    shape: Shape = RoundedCornerShape(12.dp),
    onClick: () -> Unit,
): Modifier = composed {
    // На телефоне — обычный клик; на ТВ — без ripple (не виден) + рамка фокуса
    if (!isTvDevice()) return@composed this.clickable(onClick = onClick)
    this.tvFocusRing(shape)
        .clickable(remember { MutableInteractionSource() }, indication = null, onClick = onClick)
}

/** Поставить фокус на этот элемент, как только он появился (диалоги). */
fun Modifier.tvAutoFocus(): Modifier = composed {
    if (!isTvDevice()) return@composed this
    val r = remember { FocusRequester() }
    LaunchedEffect(Unit) { r.requestWhenReady() }
    this.focusRequester(r)
}

/**
 * На ТВ кнопки не расширяем до 48dp «под палец» и отключаем ripple-подсветку
 * фокуса (её даёт рамка tvFocusRing). Без этого рамка рисовалась по невидимой
 * 48dp-зоне с зазором вокруг элемента (panel, 25.09.2026).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TvFocusTheme(content: @Composable () -> Unit) {
    if (!isTvDevice()) return content()
    CompositionLocalProvider(
        LocalMinimumInteractiveComponentSize provides Dp.Unspecified,
        LocalRippleConfiguration provides RippleConfiguration(
            color = MaterialTheme.colorScheme.primary,
            rippleAlpha = RippleAlpha(
                draggedAlpha = 0.16f, focusedAlpha = 0f,
                hoveredAlpha = 0.08f, pressedAlpha = 0.24f,
            ),
        ),
        content = content,
    )
}

/**
 * Фокус на элемент, который может ещё не существовать: строки LazyColumn
 * компонуются на этапе layout, и сразу после смены данных или прокрутки
 * requestFocus() бросает «FocusRequester is not initialized».
 */
suspend fun FocusRequester.requestWhenReady(): Boolean {
    repeat(20) {
        if (runCatching { requestFocus() }.isSuccess) return true
        delay(50)
    }
    return false
}

/** Встать фокусом на [requester] при появлении экрана и при каждой смене [keys]. */
@Composable
fun AutoFocus(requester: FocusRequester, vararg keys: Any?) {
    LaunchedEffect(*keys) { requester.requestWhenReady() }
}

/** Resolve the current row on return, even if a recent item has moved. */
@Composable
internal fun RestoreListFocus(list: LazyListState, index: Int, focus: FocusRequester, vararg keys: Any?) {
    val ambient = net.yukh.twinbox.ui.common.LocalAmbient.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val current by rememberUpdatedState(index)
    LaunchedEffect(lifecycle, list, *keys) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (ambient != null && (ambient.sleeping || ambient.restoring)) return@repeatOnLifecycle
            val row = current
            if (row >= 0) {
                if (list.layoutInfo.visibleItemsInfo.none { it.index == row }) list.scrollToItem(row)
                focus.requestWhenReady()
            }
        }
    }
}
