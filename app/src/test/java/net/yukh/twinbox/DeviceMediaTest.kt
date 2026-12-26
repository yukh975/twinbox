package net.yukh.twinbox

import kotlinx.serialization.json.Json
import net.yukh.twinbox.data.*
import org.junit.Assert.*
import org.junit.Test

class DeviceMediaTest {
    private val smb = Share("smb", "Movies", "nas")
    private val tree = Share("tree", "Local", "", kind = ShareKind.TREE, treeUri = "content://provider/tree/1")
    private val gallery = Share("gallery", "Gallery", "", kind = ShareKind.GALLERY,
        picks = listOf(LocalPick("content://photos/1", "private.jpg", 20)))

    @Test fun pathsAndDuplicates() {
        val used = mutableSetOf<String>()
        assertEquals("a_b_c.jpg", uniqueName("a/b|c.jpg", used))
        assertEquals("a_b_c (2).jpg", uniqueName("a_b_c.jpg", used))
        assertEquals("a_b_c (3).jpg", uniqueName("a_b_c.jpg", used))
        assertEquals("folder", uniqueName("folder", used))
        assertEquals("folder (2)", uniqueName("folder", used))
    }

    @Test fun privateGrantsPersistOnlyOnDevice() {
        val pic = PhotoRef("gallery", "private.jpg")
        val remote = PhotoRef("smb", "a.jpg")
        val localKey = "tree|private.mp4"
        val state = AppState(
            shares = listOf(smb, tree, gallery), favorites = listOf("smb", "tree|private"),
            favoriteFolderPaths = mapOf("tree|private" to "private"),
            smbFolderPaths = mapOf("tree" to "private"), lastShareId = "tree", lastPath = "private",
            watched = setOf("smb|a.mp4", localKey), resume = mapOf(localKey to 1024),
            resumeCard = ResumeCard(localKey, 1), lastPhotos = mapOf("gallery" to pic.path),
            photoAlbums = listOf(PhotoAlbum("album", "Mixed", listOf(remote, pic))),
            photos = PhotoSettings(autoFrame = true, frame = pic, music = PhotoRef("tree", "private"))
        )
        assertEquals(state, Json.decodeFromString<AppState>(Json.encodeToString(AppState.serializer(), state)))
        val backup = SettingsBackup.encode(state, "example".toCharArray())
        val restored = SettingsBackup.decode(backup, "example".toCharArray()).state
        assertEquals(AppState(shares = listOf(smb), favorites = listOf("smb"), watched = setOf("smb|a.mp4"),
            photoAlbums = listOf(PhotoAlbum("album", "Mixed", listOf(remote)))), restored)
        assertFalse(tree.isOn(Server("blank", "")))
        assertEquals(listOf(smb, gallery), state.dropSources(setOf(tree.id)).shares)
    }

    @Test fun deviceTileVisibility() {
        val state = AppState(startSection = HomeSection.DEVICE)
        assertEquals(HomeSection.DEVICE, state.visibleStart())
        assertNull(state.copy(hiddenSections = setOf(HomeSection.DEVICE)).visibleStart())
    }
}
