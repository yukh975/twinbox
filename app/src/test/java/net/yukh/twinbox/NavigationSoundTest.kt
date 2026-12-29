package net.yukh.twinbox

import android.view.KeyEvent
import android.view.SoundEffectConstants
import net.yukh.twinbox.ui.common.NavigationSound
import org.junit.Assert.*
import org.junit.Test

class NavigationSoundTest {
    @Test fun oneEffectPerStepEvenAfterScroll() {
        val sound = NavigationSound()
        val view = Any()
        assertNull(sound.moved(view, 1))
        var time = 10L
        for ((key, effect) in listOf(
            KeyEvent.KEYCODE_DPAD_UP to SoundEffectConstants.NAVIGATION_UP,
            KeyEvent.KEYCODE_DPAD_DOWN to SoundEffectConstants.NAVIGATION_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT to SoundEffectConstants.NAVIGATION_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT to SoundEffectConstants.NAVIGATION_RIGHT,
        )) {
            sound.press(key, view, time)
            assertEquals(effect, sound.moved(view, time + 20))
            assertNull(sound.moved(view, time + 21))
            time += 80
        }
    }

    @Test fun burstDoesNotReplayLatePressesAndRecoversImmediately() {
        val sound = NavigationSound()
        val window = Any()
        fun step(eventTime: Long, delivered: Long): Int? {
            sound.press(KeyEvent.KEYCODE_DPAD_DOWN, window, eventTime)
            return sound.moved(window, delivered)
        }
        val down = SoundEffectConstants.NAVIGATION_DOWN
        assertEquals(down, step(0, 5))
        assertNull(step(50, 180))
        assertNull(step(100, 181))
        assertEquals(down, step(175, 182))
        assertNull(step(182, 184))
        assertNull(sound.moved(window, 245))
        assertEquals(down, step(250, 260))
        sound.clear()
        assertEquals(down, step(270, 273))
    }

    @Test fun heldArrowUsesEachRepeatTimeAndNeverQueuesATail() {
        val sound = NavigationSound()
        val window = Any()
        val heard = (0L..200L step 10L).filter { time ->
            sound.press(KeyEvent.KEYCODE_DPAD_LEFT, window, time)
            sound.moved(window, time + 1) != null
        }
        assertEquals(listOf(0L, 50L, 100L, 150L, 200L), heard)
        assertNull(sound.moved(window, 250))
    }

    @Test fun noSoundOnOpenRestoreOrStaleDirection() {
        val sound = NavigationSound()
        val view = Any()
        fun arrow() = sound.press(KeyEvent.KEYCODE_DPAD_RIGHT, view, 10)
        arrow()
        assertNull(sound.moved(Any(), 20))
        assertNull(sound.moved(view, 21))
        arrow()
        sound.press(KeyEvent.KEYCODE_DPAD_CENTER, view, 15)
        assertNull(sound.moved(view, 20))
        arrow()
        assertNull(sound.moved(view, 110))
        arrow()
        sound.clear()
        assertNull(sound.moved(view, 30))
    }
}
