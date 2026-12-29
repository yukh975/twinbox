package net.yukh.twinbox.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.decodeFromString

internal class BackupSpace : IOException()

internal fun Context.checkBackupSpace(bytes: Long = SettingsBackup.MAX_BYTES.toLong()) {
    if (filesDir.usableSpace < bytes + 512L * 1024) throw BackupSpace()
}

// Device-only snapshot, including local sources. Never uploaded or included in Android backup.
internal class RestorePoint(private val context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "before-restore.bin"))
    private val alias = "twinbox.restore.v1"
    val exists get() = file.baseFile.isFile

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }

    @Synchronized fun write(state: AppState, next: AppState) {
        val data = json.encodeToString(SettingsSnapshot.serializer(),
            SettingsSnapshot(1, System.currentTimeMillis(), state)).toByteArray()
        try {
            val required = data.size.toLong() + json.encodeToString(AppState.serializer(), next).toByteArray().size
            context.checkBackupSpace(required + 256L)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            check(cipher.iv.size == 12)
            val encrypted = cipher.doFinal(data)
            val out = file.startWrite()
            try {
                out.write(cipher.iv)
                out.write(encrypted)
                file.finishWrite(out)
            } catch (error: Exception) {
                file.failWrite(out)
                throw error
            }
            check(file.readFully().contentEquals(cipher.iv + encrypted))
        } finally { data.fill(0) }
    }

    @Synchronized fun read(): SettingsSnapshot {
        val input = file.readFully()
        require(input.size > 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, input, 0, 12))
        val plain = cipher.doFinal(input, 12, input.size - 12)
        return try {
            json.decodeFromString<SettingsSnapshot>(plain.decodeToString()).also { require(it.version == 1) }
        } finally { plain.fill(0) }
    }
}
