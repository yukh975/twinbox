package net.yukh.twinbox.ui.player

import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.SurfaceView
import net.yukh.twinbox.data.ResumeCard
import net.yukh.twinbox.data.ResumePreviewCache

internal class ResumePreview(private val cache: ResumePreviewCache) {
    var surface: SurfaceView? = null
    private var requested: ResumeCard? = null

    fun save(card: ResumeCard) {
        val view = surface ?: return
        if (requested == card || !view.holder.surface.isValid || view.width <= 0 || view.height <= 0) return
        requested = card
        val scale = minOf(320f / view.width, 180f / view.height)
        val image = Bitmap.createBitmap((view.width * scale).toInt().coerceAtLeast(1),
            (view.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        try {
            PixelCopy.request(view, image, { result ->
                if (result == PixelCopy.SUCCESS) cache.save(card, image)
                else {
                    if (requested == card) requested = null
                    image.recycle()
                }
            }, Handler(Looper.getMainLooper()))
        } catch (_: IllegalArgumentException) {
            requested = null
            image.recycle() // Surface detached during navigation.
        }
    }
}
