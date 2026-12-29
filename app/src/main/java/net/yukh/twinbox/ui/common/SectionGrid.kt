package net.yukh.twinbox.ui.common

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

internal data class SectionCard(
    val id: String,
    val icon: ImageVector,
    val title: String,
    val caption: String,
    val shortTitle: String = title,
    val shortCaption: String = caption,
    val updateLabel: (@Composable () -> String?)? = null,
    val open: () -> Unit,
)

private val gap = 12.dp
private val inset = 12.dp

/** Home and Settings share the same grid. Rows are small and always composed, even off-screen. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun SectionGrid(
    cards: List<SectionCard>,
    restore: Boolean = true,
    returnFocus: FocusRequester? = null,
    reduceMotion: Boolean = false,
    cardScale: Float = 1f,
    captionsVisible: Boolean = true,
    below: (() -> Unit)? = null,
) {
    if (cards.isEmpty()) return
    val ids = cards.map { it.id }
    var selected by rememberSaveable { mutableStateOf(ids.first()) }
    var savedIndex by rememberSaveable { mutableIntStateOf(0) }
    val focus = remember(ids) { List(ids.size) { FocusRequester() } }
    val ambient = net.yukh.twinbox.ui.common.LocalAmbient.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    // A hidden section leaves its successor in the same slot, or its predecessor at the end.
    val target = ids.indexOf(selected).takeIf { it >= 0 } ?: savedIndex.coerceIn(ids.indices)
    // Keep the menu origin by ID even if the grid reflows while focus is below it.
    fun leaveGrid(index: Int) {
        if (below == null) return
        selected = ids[index]
        savedIndex = index
        below()
    }
    val currentTarget by rememberUpdatedState(target)
    LaunchedEffect(lifecycle, ids, restore) {
        if (restore) lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            if (ambient != null && (ambient.sleeping || ambient.restoring)) return@repeatOnLifecycle
            focus[currentTarget].requestWhenReady()
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val columns = ((maxWidth + gap) / (144.dp * cardScale * density.fontScale.coerceAtLeast(1f) + gap)).toInt().coerceIn(1, if (cardScale < 1f) 5 else 4)
        val width = with(density) {
            ((constraints.maxWidth - gap.roundToPx() * (columns - 1)) / columns - inset.roundToPx() * 2).coerceAtLeast(1)
        }
        val measurer = rememberTextMeasurer(cacheSize = 32)
        val titleStyle = LocalTextStyle.current.copy(fontSize = 18.sp, lineHeight = 23.sp)
        val captionStyle = LocalTextStyle.current.copy(fontSize = 13.sp, lineHeight = 18.sp)
        fun layout(value: String, style: TextStyle) =
            measurer.measure(value, style, constraints = Constraints(maxWidth = width))
        fun fit(value: String, short: String, style: TextStyle) =
            if (value != short && layout(value, style).lineCount > 2) short else value

        // A clamped Down remembers the originating column until a horizontal move.
        var returnTo by rememberSaveable(ids, columns) { mutableIntStateOf(-1) }
        Column(verticalArrangement = Arrangement.spacedBy(gap)) {
            cards.chunked(columns).forEachIndexed { row, cells ->
                val start = row * columns
                val titles = cells.map { fit(it.title, it.shortTitle, titleStyle) }
                val captions = cells.map { fit(it.caption, it.shortCaption, captionStyle) }
                // Reserve each text band separately. A caption never takes space from another card’s title.
                val titleHeight = with(density) { titles.maxOf { layout(it, titleStyle).size.height }.toDp() }
                val captionHeight = with(density) { captions.maxOf { layout(it, captionStyle).size.height }.toDp() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    cells.forEachIndexed { column, card ->
                        val index = start + column
                        val visibility = remember(card.id) { BringIntoViewRequester() }
                        var focused by remember(card.id) { mutableStateOf(false) }
                        LaunchedEffect(focused, columns, titleHeight, captionHeight) {
                            if (focused) visibility.bringIntoView()
                        }
                        Column(
                            Modifier.weight(1f).testTag("section-${card.id}")
                                .focusRequester(focus[index])
                                .let { if (index == target && returnFocus != null) it.focusRequester(returnFocus) else it }
                                .bringIntoViewRequester(visibility)
                                .onFocusChanged { focused = it.isFocused }
                                .onPreviewKeyEvent { event ->
                                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                                    val next = when (event.key) {
                                        Key.DirectionLeft -> if (column > 0) index - 1 else index
                                        Key.DirectionRight -> if (column < cells.lastIndex) index + 1 else index
                                        Key.DirectionUp -> when {
                                            row == 0 -> index
                                            returnTo >= 0 && start + cells.size == cards.size -> returnTo
                                            else -> index - columns
                                        }
                                        Key.DirectionDown -> if (start + columns < cards.size) {
                                            (index + columns).coerceAtMost(cards.lastIndex)
                                        } else {
                                            leaveGrid(index)
                                            index
                                        }
                                        Key.PageDown -> { leaveGrid(index); index }
                                        else -> return@onPreviewKeyEvent false
                                    }
                                    if (next != index) {
                                        returnTo = if (event.key == Key.DirectionDown && next < index + columns) index else -1
                                        focus[next].requestFocus()
                                    }
                                    true
                                }
                                .buttonSurface().clickable {
                                    selected = card.id
                                    savedIndex = index
                                    card.open()
                                }.padding(inset * cardScale.coerceAtMost(1f)),
                        ) {
                            SectionIcon(card.icon, card.updateLabel, reduceMotion, cardScale)
                            Spacer(Modifier.height(8.dp))
                            Text(titles[column], Modifier.fillMaxWidth().heightIn(min = titleHeight), style = titleStyle, color = TextMain)
                            if (captionsVisible) {
                                Spacer(Modifier.height(3.dp))
                                Text(captions[column], Modifier.fillMaxWidth().heightIn(min = captionHeight), style = captionStyle, color = TextDim)
                            }
                        }
                    }
                    repeat(columns - cells.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun SectionIcon(icon: ImageVector, updateLabel: (@Composable () -> String?)?, reduceMotion: Boolean, cardScale: Float) {
    val label = updateLabel?.invoke()
    val size = Modifier.size(26.dp * cardScale)
    if (label == null) {
        Icon(icon, null, size, tint = TextMain)
        return
    }

    if (reduceMotion) {
        Icon(icon, null, size.semantics { stateDescription = label }, tint = Color(0xFF62DA96))
        return
    }
    // One two-second cycle. Only the icon layer changes, not the grid or its focus.
    val pulse = rememberInfiniteTransition(label = "release")
    val opacity = pulse.animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = "releaseOpacity",
    )
    Icon(
        icon, null,
        size.semantics { stateDescription = label }.graphicsLayer { alpha = opacity.value },
        tint = Color(0xFF62DA96),
    )
}
