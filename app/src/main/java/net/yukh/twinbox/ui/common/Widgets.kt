package net.yukh.twinbox.ui.common

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Panel
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

val FocusBg = Color(0xFF3C4E6B)

@Composable
fun EmptyState(
    title: String,
    hint: String = "",
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
    focusRequester: FocusRequester? = null,
) {
    val tv = isTvDevice()
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = if (tv) Modifier else Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(title, fontSize = 26.sp, color = TextMain, textAlign = TextAlign.Center)
            if (hint.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(hint, fontSize = 17.sp, color = TextDim, textAlign = TextAlign.Center)
            }
            if (actionText != null && onAction != null) {
                Spacer(Modifier.height(24.dp))
                PillButton(actionText, onAction, focusRequester = focusRequester)
            }
        }
    }
}

/**
 * Строка списка под пульт. Подсветка — из interactionSource самого clickable:
 * onFocusChanged видит только фокус-цели после себя, и строки с ним не горели.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FocusRow(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    background: Color = Panel,
    onLongClick: (() -> Unit)? = null,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable RowScope.(focused: Boolean) -> Unit,
) {
    val src = remember { MutableInteractionSource() }
    val focused by src.collectIsFocusedAsState()
    val shape = RoundedCornerShape(10.dp)
    // Без долгого нажатия — обычный clickable. combinedClickable на пульте Xiaomi
    // съедает OK: удержание распознаётся как long press, onClick не вызывается.
    val activate = if (onLongClick == null) {
        Modifier.clickable(src, indication = null, onClick = onClick)
    } else {
        Modifier.combinedClickable(src, indication = null, onLongClick = onLongClick, onClick = onClick)
    }
    Row(
        modifier
            .fillMaxWidth()
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .clip(shape)
            .background(if (focused) FocusBg else background)
            .border(2.dp, if (focused) Accent else Color.Transparent, shape)
            .wakeFocus().then(activate)
            .padding(padding),
        verticalAlignment = Alignment.CenterVertically,
    ) { content(focused) }
}
