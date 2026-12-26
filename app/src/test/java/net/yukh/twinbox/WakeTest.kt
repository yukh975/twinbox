package net.yukh.twinbox

import net.yukh.twinbox.ui.common.WakeKeys
import net.yukh.twinbox.ui.common.keepPresentationAwake
import org.junit.Assert.*
import org.junit.Test

class WakeTest {
    @Test fun heldWakeKey() {
        val keys = WakeKeys()
        assertFalse(keys.consume(10, true))
        keys.start()
        assertTrue(keys.consume(20, true))
        keys.stop(30)
        assertTrue(keys.consume(20, false))
        assertTrue(keys.consume(20, false))
        assertFalse(keys.consume(31, true))
        assertFalse(keys.consume(31, false))
        assertTrue(keys.consume(20, false))
    }

    @Test fun systemHandledDown() {
        val keys = WakeKeys()
        keys.start()
        keys.stop(50)
        assertTrue(keys.consume(50, true))
        assertTrue(keys.consume(51, false))
        assertFalse(keys.consume(52, true))
        keys.start()
        keys.stop(60)
        assertFalse(keys.consume(61, true))
    }

    @Test fun presentationPolicy() {
        assertTrue(keepPresentationAwake(true, true, true))
        assertFalse(keepPresentationAwake(true, false, true))
        assertFalse(keepPresentationAwake(true, true, false))
        assertFalse(keepPresentationAwake(false, true, true))
    }
}
