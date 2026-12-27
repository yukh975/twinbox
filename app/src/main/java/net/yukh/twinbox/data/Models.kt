package net.yukh.twinbox.data

import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.appQuantity
import android.content.Context
import android.util.Log
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.json.Json

/** Каналы и EPG из M3U/XMLTV и шары SMB. Всё — простой JSON в filesDir. */
@Serializable
data class AppState(
    val photos: PhotoSettings = PhotoSettings(),
    val photoAlbums: List<PhotoAlbum> = emptyList(),
    val lastPhotos: Map<String, String> = emptyMap(),
    val playlists: List<Playlist> = emptyList(),
    /** SMB-серверы: адрес + логин/пароль, внутри — список шар (как в Kodi) */
    val servers: List<Server> = emptyList(),
    /** все шары этого сервера, за которые заходили, в порядке посещения */
    val shares: List<Share> = emptyList(),
    /** избранное с главной: id Share или favoriteKey папки внутри неё */
    val favorites: List<String> = emptyList(),
    /** URL полного XMLTV-гида (x-tvg-url); может быть несколько, разделитель "|" */
    val epgUrl: String = "",
    val lastChannelKey: String? = null,
    val lastShareId: String? = null,
    val lastPath: String = "",
    val smbFolderPaths: Map<String, String> = emptyMap(),
    val favoriteFolderPaths: Map<String, String> = emptyMap(),
    /** проверять обновления на GitHub при запуске */
    val autoUpdate: Boolean = true,
    val autoPlayLast: Boolean = false,
    val showStreamInfo: Boolean = false,
    val preferredAudio: String = "",
    val smbOrder: SmbOrder = SmbOrder.NAME,
    val hiddenSections: Set<HomeSection> = emptySet(),
    val reconnectAttempts: Int = 5,
    val playlistHours: Int = 6,
    val guideHours: Int = 6,
    val guideOffsetMinutes: Int = 0,
    val startSection: HomeSection? = null,
    val confirmExit: Boolean = false,
    val osdSeconds: Int = 6,
    val subtitlePercent: Int = 100,
    val subtitleColor: SubtitleColor = SubtitleColor.AUTO,
    val fileBehavior: FileBehavior = FileBehavior.ASK,
    val autoNext: Boolean = false,
    val watchedBeforeEndSec: Int = 60,
    val bufferSec: Int = 5,
    val iptvBufferSec: Int? = null,
    val hideAdultCategories: Boolean = false,
    val videoViewMode: VideoViewMode = VideoViewMode.FIT,
    /** избранные каналы — по имени: id канала зависит от позиции в плейлисте */
    val favoriteChannels: List<String> = emptyList(),
    val recentChannels: List<String> = emptyList(),
    val channelGroup: String = "",
    @Transient val playbackChannelGroup: String = "",
    /** где остановились в файлах шары: "shareId|path" → позиция, мс */
    val resume: Map<String, Long> = emptyMap(),
    val watched: Set<String> = emptySet(),
    val resumeCard: ResumeCard? = null,
)

@Serializable
data class ResumeCard(val key: String, val id: Long)

@Serializable
enum class SubtitleColor { AUTO, WHITE, YELLOW, CYAN }

@Serializable
enum class FileBehavior { ASK, RESUME, RESTART }

val SUBTITLE_SIZES = listOf(75, 100, 125, 150, 200)
val OSD_SECONDS = listOf(3, 5, 6, 10, 15, 30)
val WATCHED_BEFORE_END = listOf(0, 10, 15, 30, 60, 120, 180, 300)
fun AppState.watchedThreshold() = watchedBeforeEndSec.takeIf { it in WATCHED_BEFORE_END } ?: 60

val START_SECTIONS = listOf(HomeSection.IPTV, HomeSection.GUIDE, HomeSection.SMB, HomeSection.DEVICE, HomeSection.DLNA, HomeSection.LINK)
fun AppState.visibleStart() = startSection?.takeIf { it in START_SECTIONS && it !in hiddenSections }

enum class StorageItem { GUIDE, LOGOS, SMB, CHANNEL_HISTORY, FILE_HISTORY }

fun AppState.clearHistory(item: StorageItem): AppState = when (item) {
    StorageItem.CHANNEL_HISTORY -> copy(recentChannels = emptyList(), lastChannelKey = null)
    StorageItem.FILE_HISTORY -> copy(resume = emptyMap(), watched = emptySet(), resumeCard = null)
    else -> error("Expected history")
}

@Serializable
enum class HomeSection { IPTV, GUIDE, SMB, DLNA, LINK, FOLDERS, FAVORITES, RECENT, CONTINUE, DEVICE }

@Serializable
enum class SmbOrder { NAME, DATE, SIZE }

@Serializable
enum class VideoViewMode {
    @SerialName("fit") FIT,
    @SerialName("stretch") STRETCH,
    @SerialName("original") ORIGINAL,
}

val PLAYLIST_PERIODS = listOf(1, 3, 6, 12, 24)
val GUIDE_PERIODS = listOf(1, 3, 6, 12)
val GUIDE_OFFSETS = (-180..180 step 30).toList()
val RECONNECT_OPTIONS = listOf(0, 1, 2, 3, 5, 10)

fun AppState.nextRefreshDelay(guideLoaded: Long, now: Long): Long? {
    if (playlists.isEmpty()) return null
    fun remaining(loaded: Long, hours: Int): Long {
        val period = hours * 3600_000L
        val age = now - loaded
        return if (loaded <= 0 || age !in 0 until period) 3600_000L else period - age
    }
    val playlistDelay = playlists.minOf { remaining(it.loadedAt, playlistHours) }
    return if (guideLoaded > 0 || epgUrl.isNotBlank()) minOf(playlistDelay, remaining(guideLoaded, guideHours))
        else playlistDelay
}

val IPTV_BUFFER_OPTIONS = listOf(2, 5, 10, 15, 20, 30, 45, 60)
val SMB_BUFFER_OPTIONS = listOf(2, 5, 10, 20, 30)

fun AppState.iptvBufferSeconds(): Int =
    (iptvBufferSec ?: bufferSec).coerceIn(IPTV_BUFFER_OPTIONS.first(), IPTV_BUFFER_OPTIONS.last())

@Serializable
data class Playlist(
    val id: String,
    val name: String,
    /** Ссылка на M3U (как у OTT Navigator: http(s)-ссылка), либо локальный файл */
    val url: String,
    /** после загрузки */
    val channelCount: Int = 0,
    val loadedAt: Long = 0,
    /** ошибка последней загрузки; пусто — успешно */
    val error: String = "",
    val isXtream: Boolean = false,
)

/** SMB-шара: smb://host/share/path, логин/пароль опционально */
@Serializable
data class Server(
    val id: String,
    /** подпись для экрана: имя хоста или адрес */
    val host: String,
    val name: String = "",
    val domain: String = "",
    val user: String = "",
    val password: String = "",
    /** последняя ошибка входа (нет доступа/хост недоступен); пусто — всё ок */
    val error: String = "",
    val lastUsed: Long = 0,
)

@Serializable
data class Share(
    val id: String,
    val name: String,
    val host: String,
    val share: String = "",
    val domain: String = "",
    val user: String = "",
    val password: String = "",
    val kind: ShareKind = ShareKind.SMB,
    val treeUri: String = "",
    val picks: List<LocalPick> = emptyList(),
) {
    val local get() = kind != ShareKind.SMB
    val displayName get() = if (kind == ShareKind.GALLERY) appText(R.string.device_gallery) else name
    val location get() = if (local) displayName else "smb://$host/$share"
}

@Serializable
data class LocalPick(val uri: String, val name: String, val size: Long, val modified: Long = 0, val takenMs: Long = 0)

internal fun AppState.dropSources(ids: Set<String>): AppState {
    if (ids.isEmpty()) return this
    fun keep(key: String) = key.substringBefore('|') !in ids
    return mapPhotoRefs { ref -> ref.takeUnless { it.shareId in ids } }.copy(
        shares = shares.filterNot { it.id in ids },
        favorites = favorites.filter(::keep),
        favoriteFolderPaths = favoriteFolderPaths.filterKeys(::keep),
        smbFolderPaths = smbFolderPaths - ids,
        lastShareId = lastShareId?.takeUnless { it in ids },
        lastPath = if (lastShareId in ids) "" else lastPath,
        resume = resume.filterKeys(::keep),
        resumeCard = resumeCard?.takeIf { keep(it.key) },
        watched = watched.filterTo(mutableSetOf(), ::keep),
    )
}

fun resumeKey(shareId: String?, path: String?): String = "${shareId.orEmpty()}|${path.orEmpty()}"

fun favoriteKey(shareId: String, path: String): String = if (path.isBlank()) shareId else resumeKey(shareId, path)

fun String.isInFolder(folder: String): Boolean =
    folder.isEmpty() || this == folder || startsWith("$folder/")

fun AppState.smbStartPath(shareId: String): String =
    smbFolderPaths[shareId] ?: lastPath.takeIf { lastShareId == shareId }.orEmpty()

fun AppState.favoriteStartPath(shareId: String, folder: String): String =
    favoriteFolderPaths[favoriteKey(shareId, folder)]?.takeIf { it.isInFolder(folder) }
        ?: folder

fun AppState.favoriteFolders(): List<Pair<Share, String>> = favorites.mapNotNull { key ->
    shares.firstOrNull { it.id == key.substringBefore('|') }?.let { it to key.substringAfter('|', "") }
}

/** «1 сервер · 3 избранные папки» — папки не путаются с серверами. */
fun smbCounts(servers: Int, favoriteFolders: Int): String {
    val serversText = appQuantity(R.plurals.server_count, servers)
    if (favoriteFolders == 0) return serversText
    return serversText + " · " + appQuantity(R.plurals.favorite_folder_count, favoriteFolders)
}

fun shareId(host: String, name: String) = "sh-$host-${name.lowercase()}"

fun Share.isOn(server: Server) = !local && host == server.host && user == server.user && domain == server.domain

@Serializable
enum class ShareKind { SMB, TREE, GALLERY }

internal val json = Json { ignoreUnknownKeys = true; encodeDefaults = true; prettyPrint = true }

class PrefsStore(context: Context) {
    private val file = java.io.File(context.filesDir, "state.json")

    fun load(): AppState = runCatching {
        if (!file.exists()) AppState() else json.decodeFromString<AppState>(file.readText())
    }.onFailure { Log.e(TAG, "state.json не прочитан", it) }.getOrDefault(AppState())

    @Synchronized
    fun save(state: AppState): Boolean =
        runCatching {
            val tmp = java.io.File(file.parentFile, "state.json.tmp")
            tmp.writeText(json.encodeToString(AppState.serializer(), state))
            check(tmp.renameTo(file)) { "rename ${tmp.name}" }
            true
        }.getOrElse {
            Log.e(TAG, "state.json не сохранён", it)
            false
        }

    private companion object {
        const val TAG = "Twinbox"
    }
}
