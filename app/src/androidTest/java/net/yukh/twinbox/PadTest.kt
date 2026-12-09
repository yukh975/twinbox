package net.yukh.twinbox

import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.TimeUnit

/**
 * Пульт для ТВ: жмём НАСТОЯЩИЕ D-pad-ключи через систему (UiDevice/regen через
 * android.view.KeyEvent dispatch — как с пульта) и проверяем, какой экран получился.
 */
@RunWith(AndroidJUnit4::class)
class PadTest {
    @get:Rule val compose = createEmptyComposeRule()

    private fun key(code: Int) {
        Runtime.getRuntime().exec(arrayOf("input", "keyevent", code.toString())).waitFor(5, TimeUnit.SECONDS)
        Thread.sleep(700)
    }

    private fun count(text: String): Int =
        compose.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().size

    private fun focusedText(): List<String> {
        val out = mutableListOf<String>()
        val root = androidx.compose.ui.test.junit4.createEmptyComposeRule()
        return out
    }

    @Test
    fun printFocusState() {
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT); key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER); Thread.sleep(1500)
            val nodes = mutableListOf<String>()
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes()
            println("== ROOTS: " + compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().size)
            key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            // что за нода в фокусе: печатаем все семантические ноды, у которых Focused
            val focused = mutableListOf<String>()
            fun walk(node: androidx.compose.ui.semantics.SemanticsNode) {
                val conf = node.config
                val isFocused = conf.contains(androidx.compose.ui.semantics.SemanticsProperties.Focused)
                val t = runCatching { conf[androidx.compose.ui.semantics.SemanticsProperties.Text].joinToString(" ") { it.text } }.getOrNull()
                if (isFocused) focused += "FOCUSED node=${node.id} text=$t ${conf.toString().take(120)}"
                node.children.forEach { walk(it) }
            }
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().forEach { walk(it) }
            println("== focused nodes: $focused")
            key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            focused.clear()
            compose.onAllNodes(androidx.compose.ui.test.isRoot()).fetchSemanticsNodes().forEach { walk(it) }
            println("== focused after DOWN: $focused")
        }
    }

    @Test
    fun home_settings_dpad() {
        ActivityScenario.launch(MainActivity::class.java).use {
            Thread.sleep(2500)
            key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            key(android.view.KeyEvent.KEYCODE_DPAD_RIGHT)
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(1500)
            check(count(appText(R.string.app_language)) > 0) { "Settings did not open" }
            // The language row is focused first; Down reaches the playlist action.
            key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
            check(count(appText(R.string.add_playlist)) > 0) { "Add playlist action is missing" }
            key(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            Thread.sleep(1200)
            check(count(appText(R.string.playlist_url)) > 0) { "Playlist URL field is missing" }
            check(count(appText(R.string.name_optional)) > 0) { "Playlist name field is missing" }
        }
    }
}
