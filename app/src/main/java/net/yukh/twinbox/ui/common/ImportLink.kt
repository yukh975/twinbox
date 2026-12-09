package net.yukh.twinbox.ui.common

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.yukh.twinbox.iptv.PlaylistLink
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.TextDim

/** Чтение буфера через систему: Compose ClipboardManager на телефоне часто отдаёт пусто. */
fun readClipboardText(context: Context): String {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return ""
    if (!cm.hasPrimaryClip()) return ""
    val item = cm.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0) ?: return ""
    return item.coerceToText(context)?.toString()?.trim().orEmpty()
        .ifBlank { item.text?.toString()?.trim().orEmpty() }
        .ifBlank { item.uri?.toString().orEmpty() }
        .ifBlank { item.intent?.dataString.orEmpty() }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImportLinkBlock(
    upFocus: FocusRequester,
    onImported: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** Если ссылку разобрать нельзя — всё равно отдать сырой текст (в поле URL). */
    onRawPaste: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf("") }

    fun importText(text: String) {
        val link = PlaylistLink.find(text)
        if (link == null) {
            onRawPaste?.invoke(text.trim())
            status = if (text.isBlank()) appText(R.string.clipboard_is_empty) else appText(R.string.no_http_or_https_link_found)
        } else {
            status = ""
            onRawPaste?.invoke(link)
            onImported(link)
        }
    }

    val pickImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = withContext(Dispatchers.IO) { decodeQrFromUri(context, uri) }
            if (text == null) status = appText(R.string.no_qr_code_found_in_the) else importText(text)
        }
    }

    Column(modifier) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PillButton(appText(R.string.paste_from_clipboard), {
                val text = readClipboardText(context)
                if (text.isBlank()) status = appText(R.string.clipboard_is_empty_or_unavailable_copy) else importText(text)
            }, modifier = Modifier.focusProperties { up = upFocus })
            PillButton(appText(R.string.qr_code_from_image), {
                runCatching { pickImage.launch("image/*") }.onFailure { status = appText(R.string.no_file_picker_available) }
            }, modifier = Modifier.focusProperties { up = upFocus })
        }
        if (status.isNotBlank()) {
            Text(status, fontSize = 14.sp, color = Accent, modifier = Modifier.padding(top = 6.dp))
        }
    }
}

@Composable
fun QrView(data: String, size: Int = 360) {
    val bits = remember(data) {
        runCatching {
            QRCodeWriter().encode(data, BarcodeFormat.QR_CODE, 256, 256)
        }.getOrNull()
    }
    Box(Modifier.size(size.dp).background(Color.White).padding(16.dp)) {
        if (bits == null) {
            Text(appText(R.string.qr_code_is_too_long_open), color = Color.Black, fontSize = 12.sp)
        } else {
            Canvas(Modifier.fillMaxSize()) {
                val cell = (this.size.width / bits.width)
                for (x in 0 until bits.width) {
                    for (y in 0 until bits.height) {
                        if (bits.get(x, y)) {
                            drawRect(
                                color = Color.Black,
                                topLeft = androidx.compose.ui.geometry.Offset(x * cell, y * cell),
                                size = androidx.compose.ui.geometry.Size(cell + 0.5f, cell + 0.5f),
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun decodeQrFromUri(context: android.content.Context, uri: Uri): String? {
    val opts = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
    // downsample больших фото, чтобы не съесть память
    opts.inJustDecodeBounds = true
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    var sample = 1
    while (opts.outWidth / sample > 1600) sample *= 2
    opts.inJustDecodeBounds = false
    opts.inSampleSize = sample
    val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) } ?: return null
    val w = bmp.width
    val h = bmp.height
    val pixels = IntArray(w * h)
    bmp.getPixels(pixels, 0, w, 0, 0, w, h)
    val source = RGBLuminanceSource(w, h, pixels)
    val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
            ),
        )
    }
    return runCatching { reader.decode(BinaryBitmap(HybridBinarizer(source))).text }.getOrNull()
        ?: run {
            // второй проход: повернуть на 90° (скриншоты «альбомной» ориентации)
            val rgb = IntArray(w * h)
            bmp.getPixels(rgb, 0, w, 0, 0, w, h)
            val yuv = ByteArray(w * h) { i -> (rgb[i] and 0xFF).toByte() }
            runCatching {
                val rot = PlanarYUVLuminanceSource(yuv, w, h, 0, 0, h, w, false)
                reader.decode(BinaryBitmap(HybridBinarizer(rot))).text
            }.getOrNull()
        }
}
