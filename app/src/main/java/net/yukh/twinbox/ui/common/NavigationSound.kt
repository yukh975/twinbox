package net.yukh.twinbox.ui.common

import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import android.provider.Settings
import android.view.KeyEvent
import android.view.View
import android.view.SoundEffectConstants
import java.io.File

/** Only pair a remote press with a prompt focus change in the same window. */
internal class NavigationSound {
    private var window: Any? = null
    private var direction = 0
    private var pressedAt = 0L
    private var lastClick: Long? = null

    fun press(key: Int, sourceWindow: Any?, eventTime: Long) {
        direction = when (key) {
            KeyEvent.KEYCODE_DPAD_LEFT -> SoundEffectConstants.NAVIGATION_LEFT
            KeyEvent.KEYCODE_DPAD_RIGHT -> SoundEffectConstants.NAVIGATION_RIGHT
            KeyEvent.KEYCODE_DPAD_UP -> SoundEffectConstants.NAVIGATION_UP
            KeyEvent.KEYCODE_DPAD_DOWN -> SoundEffectConstants.NAVIGATION_DOWN
            else -> return clear()
        }
        window = sourceWindow
        pressedAt = eventTime
    }

    fun clear() {
        window = null
        lastClick = null
    }

    fun moved(destinationWindow: Any?, now: Long): Int? {
        val source = window ?: return null
        window = null
        // Use the hardware event time. Several old events can reach the UI in the same frame.
        if (source !== destinationWindow || now - pressedAt !in 0L..60L) return null
        // Skip bursts without scheduling a trailing click or slowing down focus changes.
        if (lastClick?.let { now - it < 50L } == true) return null
        lastClick = now
        return direction
    }
}

// Between the Xiaomi default (-6 dB) and the unattenuated effect in 151.
internal const val NAVIGATION_GAIN = 0.68f

internal fun deviceNavigationClick(): File? = listOf("/product", "/system", "/system/product", "/vendor")
    .map { File(it, "media/audio/ui/Effect_Tick.ogg") }
    .firstOrNull { it.isFile && it.canRead() && it.length() in 1..131072L }

/** Preload the device's own click where the firmware exposes it. Two slots let the next click start while the first decays. */
internal class NavigationTick : AutoCloseable {
    private var pool: SoundPool? = null
    private var sample = 0

    init {
        val path = deviceNavigationClick()
        if (path != null) {
            try {
                val player = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
                    AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                ).build()
                pool = player
                player.setOnLoadCompleteListener { loaded, id, status ->
                    if (pool === loaded) {
                        if (status == 0) sample = id else close()
                    }
                }
                if (player.load(path.absolutePath, 1) == 0) close()
            } catch (_: RuntimeException) {
                close()
            }
        }
    }

    fun play(): Boolean {
        val player = pool ?: return false
        if (sample == 0) return false
        // Keep the native rate. Pitching the 48 kHz Xiaomi tick up to 60 kHz loses FAST.
        return player.play(sample, NAVIGATION_GAIN, NAVIGATION_GAIN, 1, 0, 1f) != 0
    }

    override fun close() {
        val old = pool
        pool = null
        sample = 0
        old?.release()
    }
}

/** The explicit-volume overload and SoundPool both bypass the UI sound preference. */
internal fun playNavigationSound(
    view: View,
    direction: Int,
    tick: NavigationTick? = null,
    play: (AudioManager, Int, Float) -> Unit = AudioManager::playSoundEffect,
) {
    if (!view.isSoundEffectsEnabled) return
    val effect = when (direction) {
        SoundEffectConstants.NAVIGATION_LEFT -> AudioManager.FX_FOCUS_NAVIGATION_LEFT
        SoundEffectConstants.NAVIGATION_RIGHT -> AudioManager.FX_FOCUS_NAVIGATION_RIGHT
        SoundEffectConstants.NAVIGATION_UP -> AudioManager.FX_FOCUS_NAVIGATION_UP
        SoundEffectConstants.NAVIGATION_DOWN -> AudioManager.FX_FOCUS_NAVIGATION_DOWN
        else -> return
    }
    val context = view.context
    val enabled = try {
        Settings.System.getInt(context.contentResolver, Settings.System.SOUND_EFFECTS_ENABLED, -1)
    } catch (_: SecurityException) { -1 }
    if (enabled == 0) return
    if (enabled == 1 && tick?.play() == true) return
    val audio = context.getSystemService(AudioManager::class.java)
    if (enabled != 1 || audio == null) {
        view.playSoundEffect(direction)
        return
    }
    play(audio, effect, NAVIGATION_GAIN)
}
