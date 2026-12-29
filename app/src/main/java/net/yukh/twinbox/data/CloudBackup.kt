package net.yukh.twinbox.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.URL
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import javax.net.ssl.HttpsURLConnection

/** Независимый от ключа AES идентификатор. Ни код, ни настройки в открытом виде не передаются. */
object CloudBackup {
    internal const val HOST = "twinbox.yukh.net"
    private const val ENDPOINT = "https://$HOST/v1/backup"
    private val random = SecureRandom()
    class Failure(val status: Int) : IOException()

    fun newCode(): String = List(16) { random.nextInt(10) }.joinToString("")

    private fun request(op: Int, code: String, data: ByteArray = byteArrayOf()): ByteArray {
        require(code.length == 16 && code.all { it in '0'..'9' })
        val spec = PBEKeySpec(code.toCharArray(), "Twinbox.cloud.lookup.v1".toByteArray(), 210_000, 256)
        val token = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        val conn = URL(ENDPOINT).openConnection() as HttpsURLConnection
        try {
            conn.requestMethod = "POST"
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.doOutput = true
            conn.connectTimeout = 12_000
            conn.readTimeout = 35_000
            conn.setRequestProperty("Content-Type", "application/octet-stream")
            conn.setRequestProperty("Accept-Encoding", "identity")
            conn.setFixedLengthStreamingMode(33 + data.size)
            conn.outputStream.use { it.write(op); it.write(token); it.write(data) }
            val expected = when (op) { 1 -> 201; 2 -> 200; else -> 204 }
            if (conn.responseCode != expected) throw Failure(conn.responseCode)
            if (op != 2) return byteArrayOf()
            return conn.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    require(output.size() + n <= SettingsBackup.MAX_BYTES)
                    output.write(buffer, 0, n)
                }
                output.toByteArray()
            }
        } finally {
            token.fill(0)
            conn.disconnect()
        }
    }

    fun create(state: AppState): String {
        repeat(3) {
            val code = newCode()
            try {
                request(1, code, SettingsBackup.encode(state, code.toCharArray()))
                return code
            } catch (e: Failure) {
                if (e.status != 409) throw e
            }
        }
        throw Failure(409)
    }

    fun load(code: String): SettingsSnapshot = SettingsBackup.decode(request(2, code), code.toCharArray())

    fun delete(code: String) { request(3, code) }
}
