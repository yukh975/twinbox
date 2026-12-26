package net.yukh.twinbox

import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.settings.ResetControl
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
class PhotoSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun cancelAndRestoreFocus() {
        var changed by mutableStateOf(true)
        compose.setContent {
            val manager = LocalInputModeManager.current
            LaunchedEffect(manager) { manager.requestInputMode(InputMode.Keyboard) }
            ResetControl("Photos", changed) { changed = false; true }
        }
        fun waitFocused(id: Int) = compose.waitUntil(3000) {
            compose.onAllNodes(hasText(appText(id)) and isFocused()).fetchSemanticsNodes().size == 1
        }
        val reset = compose.onNodeWithText(appText(R.string.section_reset))
        val message = compose.onNodeWithText(appText(R.string.section_done))
        reset.performClick()
        waitFocused(R.string.cancel)
        compose.onNodeWithText(appText(R.string.cancel)).assertIsFocused().performClick()
        waitFocused(R.string.section_reset)
        reset.assertIsEnabled().assertIsFocused()
        message.assertDoesNotExist()
        reset.performClick()
        waitFocused(R.string.cancel)
        compose.onNodeWithText(appText(R.string.cancel)).assertIsFocused()
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)
        waitFocused(R.string.section_reset)
        reset.assertIsEnabled().assertIsFocused()
        message.assertDoesNotExist()
        reset.performClick()
        compose.onNodeWithText(appText(R.string.section_apply)).performClick()
        waitFocused(R.string.section_reset)
        reset.assertIsNotEnabled().assertIsFocused()
        message.assertIsDisplayed()
        compose.mainClock.advanceTimeBy(3100)
        message.assertDoesNotExist()
        reset.assertIsFocused()
    }
}
