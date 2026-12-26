package net.yukh.twinbox.data

import kotlinx.serialization.Serializable

@Serializable data class PhotoRef(val shareId: String, val path: String) {
    val folder get() = path.substringBeforeLast('/', "")
    val key get() = favoriteKey(shareId, path)
}

@Serializable data class PhotoAlbum(val id: String, val name: String, val photos: List<PhotoRef>)
@Serializable enum class PhotoBackground { BLACK, WHITE, BLUR }
@Serializable enum class PhotoOrder { NAME, TAKEN, MODIFIED }
@Serializable enum class PhotoTransition { NONE, FADE, SLIDE }
@Serializable enum class PhotoCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

@Serializable data class PhotoSettings(
    val scale: VideoViewMode = VideoViewMode.FIT,
    val background: PhotoBackground = PhotoBackground.BLACK,
    val filename: Boolean = false,
    val counter: Boolean = false,
    val date: Boolean = false,
    val cacheMb: Int = 32,
    val grid: Boolean = false,
    val recursive: Boolean = false,
    val order: PhotoOrder = PhotoOrder.NAME,
    val interval: Int = 5,
    val transition: PhotoTransition = PhotoTransition.FADE,
    val durationMs: Int = 500,
    val kenBurns: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: Boolean = true,
    val music: PhotoRef? = null,
    val volume: Int = 30,
    val timerMinutes: Int = 0,
    val pauseIcon: Boolean = true,
    val corner: PhotoCorner = PhotoCorner.TOP_RIGHT,
    val frame: PhotoRef? = null,
    val autoFrame: Boolean = false,
    val clock: Boolean = false,
)

fun AppState.validatePhotos() {
    val ids = shares.map { it.id }.toSet()
    fun valid(ref: PhotoRef) = ref.shareId in ids && '\\' !in ref.path &&
        ref.path.split('/').none { it == ".." || it == "." }
    with(photos) {
        require(cacheMb in 0..256 && interval in 2..3600 && durationMs in 0..2000)
        require(timerMinutes in 0..1440 && volume in 0..100)
        require(listOfNotNull(music, frame).all(::valid) && (!autoFrame || frame != null))
    }
    require(photoAlbums.distinctBy { it.id }.size == photoAlbums.size)
    require(photoAlbums.all { album -> album.name.isNotBlank() && album.photos.all { valid(it) && it.path.isNotBlank() } })
}

internal fun AppState.mapPhotoRefs(map: (PhotoRef) -> PhotoRef?): AppState {
    val frame = photos.frame?.let(map)
    return copy(
        photos = photos.copy(frame = frame, autoFrame = photos.autoFrame && frame != null, music = photos.music?.let(map)),
        photoAlbums = photoAlbums.map { it.copy(photos = it.photos.mapNotNull(map).distinct()) },
        lastPhotos = lastPhotos.mapNotNull { (key, path) ->
            map(PhotoRef(key.substringBefore('|'), path))?.let { favoriteKey(it.shareId, it.folder) to it.path }
        }.toMap(),
    )
}

enum class SettingsGroup { IPTV, IPTV_OPTIONS, SMB, PLAYER, APPEARANCE, HOME, SECTIONS, PHOTOS }

fun AppState.defaultsFor(group: SettingsGroup): AppState {
    val d = AppState()
    return when (group) {
        SettingsGroup.IPTV_OPTIONS -> copy(reconnectAttempts = d.reconnectAttempts, playlistHours = d.playlistHours,
            guideHours = d.guideHours, guideOffsetMinutes = d.guideOffsetMinutes)
        SettingsGroup.IPTV -> defaultsFor(SettingsGroup.IPTV_OPTIONS).copy(
            autoPlayLast = d.autoPlayLast, hideAdultCategories = d.hideAdultCategories, epgUrl = d.epgUrl,
            iptvBufferSec = if (iptvBufferSeconds() == d.iptvBufferSeconds()) iptvBufferSec else d.iptvBufferSeconds())
        SettingsGroup.SMB -> copy(smbOrder = d.smbOrder, fileBehavior = d.fileBehavior)
        SettingsGroup.APPEARANCE -> copy(osdSeconds = d.osdSeconds, subtitleColor = d.subtitleColor, subtitlePercent = d.subtitlePercent)
        SettingsGroup.PLAYER -> defaultsFor(SettingsGroup.APPEARANCE).copy(
            showStreamInfo = d.showStreamInfo, preferredAudio = d.preferredAudio, autoNext = d.autoNext,
            watchedBeforeEndSec = d.watchedBeforeEndSec,
            videoViewMode = d.videoViewMode, bufferSec = d.bufferSec,
            iptvBufferSec = if (bufferSec == d.bufferSec) iptvBufferSec else iptvBufferSeconds())
        SettingsGroup.HOME -> copy(startSection = d.startSection, confirmExit = d.confirmExit, hiddenSections = d.hiddenSections)
        SettingsGroup.SECTIONS -> copy(hiddenSections = d.hiddenSections)
        SettingsGroup.PHOTOS -> copy(photos = d.photos)
    }
}
