package net.yukh.twinbox.ui.smb

import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import kotlinx.coroutines.*
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.data.*
import net.yukh.twinbox.smb.SmbItem
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.theme.TextMain
import java.io.InputStream
import java.util.Locale

internal const val SAMPLE_LIMIT = 16 * 1024 * 1024
internal data class SpeedSample(val bytes: Long, val nanos: Long) {
    val mbps get() = bytes * 8000.0 / nanos.coerceAtLeast(1)
}

internal suspend fun sampleRead(open: () -> InputStream): SpeedSample {
    val buffer = ByteArray(64 * 1024)
    var count = 0
    return open().use { stream ->
        val start = System.nanoTime()
        while (count < SAMPLE_LIMIT && System.nanoTime() - start < 6_000_000_000L) {
            currentCoroutineContext().ensureActive()
            val read = stream.read(buffer, 0, minOf(buffer.size, SAMPLE_LIMIT - count))
            if (read <= 0) break
            count += read
        }
        check(count > 0)
        SpeedSample(count.toLong(), System.nanoTime() - start)
    }
}

@Composable
internal fun ShareSpeed(repo: AppRepo, share: Share, files: List<SmbItem>, close: () -> Unit) {
    val source = remember(files) { files.filter { !it.isDir && it.size > 0 }.maxByOrNull { it.size } }
    var running by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    LaunchedEffect(running) {
        if (!running || source == null) return@LaunchedEffect
        message = try {
            val speed = withContext(Dispatchers.IO) { sampleRead { repo.media.stream(share, source.path, 0L) } }
            appText(R.string.smb_measured, String.format(Locale.getDefault(), "%.1f", speed.mbps),
                String.format(Locale.getDefault(), "%.2f", speed.bytes / 1048576.0))
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { appText(R.string.smb_probe_failed) }
        running = false
    }
    PhotoDialog(appText(R.string.smb_speed), close, R.string.close) { focus ->
        if (source == null) Text(appText(R.string.smb_probe_failed), color = TextMain)
        else {
            Text(source.name, color = TextMain)
            Text(appText(R.string.smb_probe_info), color = TextMain)
            if (running) LinearProgressIndicator()
            if (message.isNotBlank()) Text(message, color = TextMain)
            PillButton(appText(if (running) R.string.stop else R.string.smb_probe_start),
                { message = ""; running = !running }, focusRequester = focus)
        }
    }
}
