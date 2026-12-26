package net.yukh.twinbox.ui.common

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import net.yukh.twinbox.ui.theme.PanelHi
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.TextDim
import net.yukh.twinbox.ui.theme.TextMain

fun screenContentPad(): Dp = 16.dp

/** Content stays visible on TVs that crop the outer edges of the picture. */
@Composable
internal fun Modifier.tvSafeAreaPadding(): Modifier {
    if (!isTvDevice()) return this
    val window = LocalConfiguration.current
    return padding(
        horizontal = window.screenWidthDp.dp * 0.05f,
        vertical = window.screenHeightDp.dp * 0.05f,
    )
}

/** Follow the same nested Back handlers as the remote, including backup and SMB. */
@Composable
internal fun HeaderBackButton() {
    val dispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher ?: return
    val keyboard = LocalSoftwareKeyboardController.current
    Box(
        Modifier.size(48.dp).buttonSurface().clickable(role = Role.Button) {
            keyboard?.hide()
            dispatcher.onBackPressed()
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, appText(R.string.back_164), tint = TextMain)
    }
    Spacer(Modifier.width(12.dp))
}

/** Каркас экранов: заголовок слева, действия справа, подсказки по кнопкам снизу. */
@Composable
fun ScreenScaffold(
    title: String,
    subtitle: String = "",
    actions: @Composable () -> Unit = {},
    showBack: Boolean = false,
    content: @Composable () -> Unit,
) {
    val tv = isTvDevice()
    val pad = screenContentPad()
    Column(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)) {
        Row(
            Modifier.fillMaxWidth().padding(start = pad, end = pad, top = if (tv) 26.dp else 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBack) HeaderBackButton()
            Column(Modifier.weight(1f)) {
                Text(title, fontSize = if (tv) 32.sp else 24.sp, color = TextMain)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, fontSize = 16.sp, color = TextDim, modifier = Modifier.padding(top = 2.dp))
                }
            }
            actions()
        }
        Box(Modifier.weight(1f)) { content() }
        if (tv) HintBar()
    }
}

/** Клавиша OK с удержанием: в подсказке «OK» и значок, без слова «долго». */
const val OK_HOLD = "OK*"

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HintBar(extra: List<Pair<String, String>> = emptyList()) {
    FlowRow(
        Modifier
            .fillMaxWidth()
            .background(Bg.copy(alpha = 0.92f))
            .padding(horizontal = screenContentPad(), vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val hints = extra.ifEmpty {
            listOf("OK" to appText(R.string.select), "↑ ↓ ← →" to appText(R.string.navigate), "BACK" to appText(R.string.back))
        }
        hints.forEach { (key, text) -> Hint(key, text) }
    }
}

@Composable
private fun Hint(key: String, text: String) {
    val hold = key == OK_HOLD
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier
                .background(Color(0xFF232B36), RoundedCornerShape(6.dp))
                .border(1.dp, Color(0xFF39424F), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(if (hold) "OK" else key, fontSize = 12.sp, color = Accent)
            if (hold) {
                Spacer(Modifier.width(4.dp))
                HoldMark()
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(text, fontSize = 13.sp, color = TextDim)
    }
}

/** Кольцо с незамкнутой дугой — удержание кнопки. */
@Composable
private fun HoldMark() {
    Canvas(Modifier.size(12.dp)) {
        val stroke = Stroke(width = 1.6.dp.toPx(), cap = StrokeCap.Round)
        drawArc(
            color = Accent.copy(alpha = 0.28f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = stroke,
        )
        drawArc(
            color = Accent,
            startAngle = -90f,
            sweepAngle = 250f,
            useCenter = false,
            style = stroke,
        )
    }
}

internal fun Modifier.buttonSurface(selected: Boolean = false): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(9.dp)
    this.wakeFocus().onFocusChanged { focused = it.hasFocus }
        .clip(shape)
        .background(if (focused) FocusBg else PanelHi)
        .border(
            if (focused) 3.dp else 1.dp,
            when {
                focused -> Accent
                selected -> TextMain
                else -> Color(0xFF394452)
            },
            shape,
        )
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    focusRequester: FocusRequester? = null,
    enabled: Boolean = true,
) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier
            .let { if (focusRequester != null) it.focusRequester(focusRequester) else it }
            .buttonSurface()
            .clickable(src, indication = null, enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (enabled) TextMain else TextDim,
            fontSize = 15.sp,
        )
    }
}
