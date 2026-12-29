package net.yukh.twinbox.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@Serializable
data class SettingsSnapshot(val version: Int, val createdAt: Long, val state: AppState)

/** Только настройки и история. Содержимое, включая дату, аутентифицировано до разбора JSON. */
object SettingsBackup {
    const val MAX_BYTES = 4 * 1024 * 1024
    private val magic = "TWINBOX1".toByteArray()
    private val random = SecureRandom()
    private val format = Json { encodeDefaults = true }
    private const val HEADER = 8 + 16 + 12

    private fun portable(input: AppState): AppState {
        // Grants and local media names belong only to the device that picked them.
        val state = input.dropSources(input.shares.filter { it.local }.map { it.id }.toSet())
        require(state.shares.all { it.treeUri.isEmpty() && it.picks.isEmpty() })
        require(state.playlists.all { it.id.matches(Regex("[A-Za-z0-9_-]{1,128}")) &&
            (it.url.startsWith("https://", true) || it.url.startsWith("http://", true)) })
        require(state.playlists.distinctBy { it.id }.size == state.playlists.size)
        require(state.bufferSec in 1..60 && state.iptvBufferSec?.let { it in 1..60 } != false)
        require(state.reconnectAttempts in RECONNECT_OPTIONS && state.guideOffsetMinutes in GUIDE_OFFSETS)
        require(state.playlistHours in PLAYLIST_PERIODS && state.guideHours in GUIDE_PERIODS)
        require(state.osdSeconds in OSD_SECONDS && state.subtitlePercent in SUBTITLE_SIZES)
        require(state.startSection == null || state.startSection in START_SECTIONS)
        require(state.cardSize in 80..125 && state.interfaceScale in 85..130 && state.continueCount in 1..10)
        require(state.speedPercent in 50..200 && state.subtitleDelayMs in -5000..5000)
        require(state.seekStep in 5..60 && state.bigSeekMinutes in 1..15)
        require(state.folderLayouts.size <= 200 && state.slidePositions.size <= 100)
        state.validatePhotos()
        require(state.resume.values.all { it >= 0 })
        return state.copy(
            playlists = state.playlists.map { it.copy(loadedAt = 0, channelCount = 0, error = "") },
            servers = state.servers.map { it.copy(error = "", lastUsed = 0) },
            playbackChannelGroup = "",
            resumeCard = null,
            seriesAudio = null,
        )
    }

    private fun cipher(mode: Int, password: CharArray, header: ByteArray): Cipher {
        require(password.isNotEmpty())
        val spec = PBEKeySpec(password, header.copyOfRange(8, 24), 600_000, 256)
        val key = try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
        return try {
            Cipher.getInstance("AES/GCM/NoPadding").apply {
                init(mode, SecretKeySpec(key, "AES"), GCMParameterSpec(128, header, 24, 12))
                updateAAD(header)
            }
        } finally {
            key.fill(0)
        }
    }

    fun encode(state: AppState, password: CharArray): ByteArray {
        val snapshot = SettingsSnapshot(1, System.currentTimeMillis(), portable(state))
        val plain = format.encodeToString(SettingsSnapshot.serializer(), snapshot).toByteArray()
        try {
            require(plain.size <= MAX_BYTES - HEADER - 16)
            val header = magic + ByteArray(28).also(random::nextBytes)
            return header + cipher(Cipher.ENCRYPT_MODE, password, header).doFinal(plain)
        } finally {
            plain.fill(0)
        }
    }

    fun decode(bytes: ByteArray, password: CharArray): SettingsSnapshot {
        require(bytes.size in (HEADER + 16)..MAX_BYTES && bytes.copyOfRange(0, 8).contentEquals(magic))
        val plain = cipher(Cipher.DECRYPT_MODE, password, bytes.copyOfRange(0, HEADER))
            .doFinal(bytes, HEADER, bytes.size - HEADER)
        return try {
            val snapshot = format.decodeFromString(SettingsSnapshot.serializer(), plain.decodeToString())
            require(snapshot.version == 1 && snapshot.createdAt > 0)
            snapshot.copy(state = portable(snapshot.state))
        } finally {
            plain.fill(0)
        }
    }
}
