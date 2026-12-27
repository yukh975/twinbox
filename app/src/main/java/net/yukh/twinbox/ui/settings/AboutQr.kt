package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import net.yukh.twinbox.R
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.theme.Bg
import net.yukh.twinbox.ui.theme.TextMain

@Composable
internal fun AboutQr(url: String, close: () -> Unit) {
    // Stay in the activity window so dream wake-up keys and their repeats are filtered
    // before Back or the focused button can receive them.
    BackHandler(onBack = close)
    val focus = remember { FocusRequester() }
    AutoFocus(focus)
    val hint = stringResource(if (url == PLAY_URL) R.string.notice_play_hint else R.string.notice_site_hint)
    BoxWithConstraints(Modifier.fillMaxSize().background(Bg).windowInsetsPadding(WindowInsets.safeDrawing)
        .padding(16.dp), contentAlignment = Alignment.Center) {
        if (maxWidth > maxHeight && maxWidth >= 540.dp) {
            val side = minOf(maxHeight, maxWidth * .55f)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Code(url, Modifier.size(side))
                Column(
                    Modifier.weight(1f).padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                ) {
                    Text(hint, color = TextMain, fontSize = 17.sp, lineHeight = 23.sp, textAlign = TextAlign.Center)
                    AboutButton(stringResource(R.string.project_link_close), focus, compact = true, click = close)
                }
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Code(url, Modifier.weight(1f, fill = false).aspectRatio(1f))
                Text(hint, color = TextMain, fontSize = 16.sp, textAlign = TextAlign.Center)
                AboutButton(stringResource(R.string.project_link_close), focus, compact = true, click = close)
            }
        }
    }
}

@Composable
private fun Code(url: String, modifier: Modifier) {
    // Keep ZXing's four-module quiet zone, scale whole modules to exact device pixels.
    val bits = remember(url) { QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, 1, 1) }
    Canvas(modifier.background(Color.White).testTag("about-qr")) {
        val step = (size.minDimension / bits.width).toInt().toFloat()
        val origin = ((size.minDimension - bits.width * step) / 2).toInt()
        for (x in 0 until bits.width) for (y in 0 until bits.height) {
            if (bits[x, y]) drawRect(Color.Black, Offset(origin + step * x, origin + step * y), Size(step, step))
        }
    }
}
