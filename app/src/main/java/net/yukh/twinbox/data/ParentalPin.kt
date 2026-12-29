package net.yukh.twinbox.data

import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class PinMode { OFF, LOCKED, OPEN }
internal enum class PinAction { SET, UNLOCK, REMOVE }
internal enum class PinResult { OK, WRONG, WAIT, ERROR }

/** A local control over IPTV adult groups. Never transferred by restoring preferences. */
internal class ParentalPin(
    private val file: File,
    private val deviceKey: (create: Boolean) -> SecretKey = ::parentalKey,
) {
    private val current = MutableStateFlow(if (file.exists()) PinMode.LOCKED else PinMode.OFF)
    val mode = current.asStateFlow()
    private var failures = 0
    private var retryAt = 0L
    private var generation = 0
    private var busy = false

    fun lock() {
        generation++
        if (current.value == PinMode.OPEN) current.value = PinMode.LOCKED
    }

    // 149 stored 16 bytes of salt followed by 32 bytes of PBKDF2.
    private fun derive(pin: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 210_000, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    // Version 2 requires this installation's Android Keystore key even with a copy of the file.
    private fun tag(key: SecretKey, pin: String, salt: ByteArray): ByteArray {
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(key)
        mac.update(salt)
        val digits = pin.toByteArray()
        return try { mac.doFinal(digits) } finally { digits.fill(0) }
    }

    private fun save(pin: String, migrate: Boolean) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val bytes = try {
            byteArrayOf(2) + salt + tag(deviceKey(true), pin, salt)
        } catch (e: Exception) {
            // A few older TVs lack a working HMAC provider. Keep the original protection there.
            if (migrate) return
            salt + derive(pin, salt)
        }
        val tmp = File(file.parentFile, file.name + ".tmp")
        try {
            tmp.writeBytes(bytes)
            check(file.exists() == migrate && tmp.renameTo(file))
        } finally { tmp.delete() }
    }

    private fun verify(pin: String, migrate: Boolean): Boolean {
        val bytes = file.readBytes()
        if (bytes.size == 48) {
            val valid = MessageDigest.isEqual(bytes.copyOfRange(16, 48), derive(pin, bytes.copyOf(16)))
            // A failed migration must leave the verified old PIN intact.
            if (valid && migrate) try { save(pin, migrate = true) } catch (_: java.io.IOException) { }
            return valid
        }
        check(bytes.size == 49 && bytes[0] == 2.toByte())
        return MessageDigest.isEqual(bytes.copyOfRange(17, 49),
            tag(deviceKey(false), pin, bytes.copyOfRange(1, 17)))
    }

    suspend fun submit(action: PinAction, pin: String): PinResult {
        if (pin.length != 4 || pin.any { it !in '0'..'9' }) return PinResult.WRONG
        if (busy || System.nanoTime() < retryAt) return PinResult.WAIT
        val session = generation
        busy = true
        try {
            if (action == PinAction.SET) {
                if (current.value != PinMode.OFF) return PinResult.ERROR
                // Keep the in-memory gate consistent with a completed write if the dialog closes.
                withContext(NonCancellable) {
                    withContext(Dispatchers.IO) { save(pin, migrate = false) }
                    current.value = PinMode.LOCKED
                }
            } else {
                val valid = withContext(Dispatchers.IO) { verify(pin, migrate = action == PinAction.UNLOCK) }
                if (session != generation) return PinResult.ERROR
                if (!valid) {
                    if (++failures >= 5) {
                        failures = 0
                        retryAt = System.nanoTime() + 30_000_000_000L
                        return PinResult.WAIT
                    }
                    return PinResult.WRONG
                }
                if (action == PinAction.REMOVE) {
                    withContext(NonCancellable) {
                        check(withContext(Dispatchers.IO) { file.delete() })
                        current.value = PinMode.OFF
                    }
                } else current.value = PinMode.OPEN
            }
            failures = 0
            return PinResult.OK
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { return PinResult.ERROR }
        finally { busy = false }
    }
}
