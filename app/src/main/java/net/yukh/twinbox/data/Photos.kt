package net.yukh.twinbox.data

import kotlinx.serialization.Serializable

@Serializable data class PhotoRef(val shareId: String, val path: String) {
    val folder get() = path.substringBeforeLast('/', "")
    val key get() = favoriteKey(shareId, path)
}

internal fun AppState.frameFolder(): PhotoRef? =
    photos.frame?.takeIf { folder -> shares.any { it.id == folder.shareId } }

internal const val STARRED_PHOTOS = "twinbox.favorite.photos"
internal fun AppState.favoritePhoto(ref: PhotoRef) =
    photoAlbums.firstOrNull { it.id == STARRED_PHOTOS }?.photos?.contains(ref) == true

internal fun AppState.toggleStar(ref: PhotoRef): AppState {
    val current = photoAlbums.firstOrNull { it.id == STARRED_PHOTOS }?.photos.orEmpty()
    val next = if (ref in current) current - ref else current + ref
    val others = photoAlbums.filterNot { it.id == STARRED_PHOTOS }
    return copy(photoAlbums = if (next.isEmpty()) others else listOf(PhotoAlbum(STARRED_PHOTOS, "★", next)) + others)
}

@Serializable data class PhotoAlbum(val id: String, val name: String, val photos: List<PhotoRef>)
@Serializable enum class PhotoBackground { BLACK, WHITE, BLUR }
@Serializable enum class PhotoOrder { NAME, TAKEN, MODIFIED }
@Serializable enum class PhotoTransition { NONE, FADE, SLIDE, RANDOM }
@Serializable enum class PhotoCorner { TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT }

@Serializable data class PhotoSettings(
    val scale: VideoViewMode = VideoViewMode.FIT,
    val background: PhotoBackground = PhotoBackground.BLACK,
    val filename: Boolean = false,
    val counter: Boolean = false,
    val date: Boolean = false,
    val location: Boolean = false,
    val labelOpacity: Int = 100,
    val labelTimeout: Int = 0,
    val cacheMb: Int = 32,
    val grid: Boolean = false,
    val rememberPhotoPosition: Boolean = true,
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
    val frameShuffle: Boolean = true,
    val includeClips: Boolean = false,
    val clipSound: Boolean = false,
    val clock: Boolean = false,
)

internal fun AppState.remembersPhotoPosition(folderKey: String) =
    folderLayouts[folderKey]?.rememberPhotoPosition ?: photos.rememberPhotoPosition

internal fun AppState.lastPhoto(folderKey: String) =
    if (remembersPhotoPosition(folderKey)) lastPhotos[folderKey] else null

internal const val FRAME_POSITION_PREFIX = "frame:"

internal fun AppState.withPhotoPosition(ref: PhotoRef, slideshow: String?): AppState {
    val key = favoriteKey(ref.shareId, ref.folder)
    val remember = slideshow?.startsWith(FRAME_POSITION_PREFIX) != true && remembersPhotoPosition(key)
    if (!remember && slideshow == null) return this
    return copy(
        lastPhotos = if (remember) lastPhotos + (key to ref.path) else lastPhotos,
        slidePositions = if (slideshow == null) slidePositions else
            ((slidePositions - slideshow) + (slideshow to ref)).toList().takeLast(100).toMap(),
    )
}

fun AppState.validatePhotos() {
    val ids = shares.map { it.id }.toSet()
    fun valid(ref: PhotoRef) = ref.shareId in ids && '\\' !in ref.path &&
        ref.path.split('/').none { it == ".." || it == "." }
    with(photos) {
        require(labelOpacity in 20..100 && labelTimeout in 0..60)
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
        slidePositions = slidePositions.mapNotNull { (k, ref) -> map(ref)?.let { k to it } }.toMap(),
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
            hiddenGroups = emptySet(), hiddenChannels = emptySet(), autoPlayLast = d.autoPlayLast, hideAdultCategories = d.hideAdultCategories, epgUrl = d.epgUrl,
            iptvBufferSec = if (iptvBufferSeconds() == d.iptvBufferSeconds()) iptvBufferSec else d.iptvBufferSeconds())
        SettingsGroup.SMB -> copy(folderLayouts = emptyMap(), smbOrder = d.smbOrder, fileBehavior = d.fileBehavior)
        SettingsGroup.APPEARANCE -> copy(osdSeconds = d.osdSeconds, subtitleColor = d.subtitleColor, subtitlePercent = d.subtitlePercent)
        SettingsGroup.PLAYER -> defaultsFor(SettingsGroup.APPEARANCE).copy(
            showStreamInfo = d.showStreamInfo, preferredAudio = d.preferredAudio, audioDelayMs = 0, seriesAudio = null, autoNext = d.autoNext,
            speedPercent = 100, subtitleDelayMs = 0, seekStep = 10, bigSeekMinutes = 5,
            watchedBeforeEndSec = d.watchedBeforeEndSec,
            videoViewMode = d.videoViewMode, bufferSec = d.bufferSec,
            iptvBufferSec = if (bufferSec == d.bufferSec) iptvBufferSec else iptvBufferSeconds())
        SettingsGroup.HOME -> copy(continueCount = 1, startSection = d.startSection, confirmExit = d.confirmExit,
            navigationSounds = d.navigationSounds, hiddenSections = d.hiddenSections, homeOrder = d.homeOrder,
            shelfOrder = d.shelfOrder, showClock = d.showClock, reduceMotion = false,
            cardSize = 100, cardCaptions = true, interfaceScale = 100)
        SettingsGroup.SECTIONS -> copy(hiddenSections = d.hiddenSections, homeOrder = d.homeOrder,
            shelfOrder = d.shelfOrder, showClock = d.showClock, reduceMotion = false,
            cardSize = 100, cardCaptions = true, interfaceScale = 100)
        SettingsGroup.PHOTOS -> copy(photos = d.photos)
    }
}
