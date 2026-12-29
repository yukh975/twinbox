package net.yukh.twinbox

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.data.*
import org.junit.Test
import java.io.File
import kotlin.system.measureTimeMillis

class DevicePinTest {
    @Test fun migrates149OnlyOnSuccessfulUnlock() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pin-test-migrate")
        file.delete()
        try {
            val legacy = ParentalPin(file) { error("No Android Keystore") }
            check(legacy.submit(PinAction.SET, "0192") == PinResult.OK)
            val before = file.readBytes()
            check(before.size == 48)
            val pin = ParentalPin(file)
            check(pin.submit(PinAction.UNLOCK, "0193") == PinResult.WRONG)
            check(file.readBytes().contentEquals(before))
            check(pin.submit(PinAction.UNLOCK, "0192") == PinResult.OK)
            check(file.length() == 49L)
            val unavailable = ParentalPin(file) { error("Key unavailable") }
            check(unavailable.submit(PinAction.UNLOCK, "0192") == PinResult.ERROR)
            check(unavailable.mode.value == PinMode.LOCKED)
            val restored = ParentalPin(file)
            check(restored.submit(PinAction.UNLOCK, "0192") == PinResult.OK)
            restored.lock()
            repeat(4) { check(restored.submit(PinAction.UNLOCK, "0193") == PinResult.WRONG) }
            check(restored.submit(PinAction.UNLOCK, "0193") == PinResult.WAIT)
            check(restored.submit(PinAction.UNLOCK, "0192") == PinResult.WAIT)
            check(restored.mode.value == PinMode.LOCKED)
        } finally { file.delete() }
    }

    @Test fun pinLifecycle() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pin-test-device")
        file.delete()
        try {
            val initial = ParentalPin(file)
            val set = measureTimeMillis { check(initial.submit(PinAction.SET, "0192") == PinResult.OK) }
            check(file.length() == 49L)
            val fresh = ParentalPin(file)
            check(fresh.mode.value == PinMode.LOCKED)
            val open = measureTimeMillis { check(fresh.submit(PinAction.UNLOCK, "0192") == PinResult.OK) }
            Log.i("DevicePinTest", "set=$set ms, open=$open ms")
            check(fresh.mode.value == PinMode.OPEN)
            fresh.lock()
            check(fresh.submit(PinAction.UNLOCK, "0193") == PinResult.WRONG)
            check(fresh.mode.value == PinMode.LOCKED)
            check(fresh.submit(PinAction.REMOVE, "0192") == PinResult.OK)
            check(!file.exists())
        } finally { file.delete() }
    }
}
