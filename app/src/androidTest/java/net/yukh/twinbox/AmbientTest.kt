package net.yukh.twinbox

import android.content.Intent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.text.TextRange
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.common.*
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class AmbientTest {
    @get:Rule val compose = createComposeRule()
    private val ambient = TvAmbient()
    private fun dream(action: String) = compose.runOnIdle {
        ambient.onReceive(InstrumentationRegistry.getInstrumentation().targetContext, Intent(action))
    }
    private fun wake() {
        dream(Intent.ACTION_DREAMING_STOPPED)
        compose.waitForIdle()
        compose.waitUntil(5000) { !ambient.restoring }
    }

    @Test fun restoreTarget() {
        val a = FocusRequester()
        val b = FocusRequester()
        var enabled by mutableStateOf(true)
        compose.setContent {
            TvAmbientHost(ambient) {
                Column {
                    PillButton("A", {}, focusRequester = a)
                    PillButton("B", {}, focusRequester = b, enabled = enabled)
                    PillButton("C", {})
                    PillButton("D", {})
                }
            }
        }
        compose.runOnIdle { b.requestFocus() }
        dream(Intent.ACTION_DREAMING_STARTED)
        compose.runOnIdle { a.requestFocus() }
        wake()
        compose.onNodeWithText("B").assertIsFocused()
        dream(Intent.ACTION_DREAMING_STARTED)
        compose.runOnIdle { enabled = false }
        wake()
        check(listOf("A", "C").any { compose.onNodeWithText(it).fetchSemanticsNode().config[SemanticsProperties.Focused] })
    }

    @Test fun preserveEditing() {
        val a = FocusRequester()
        val b = FocusRequester()
        var value by mutableStateOf("example")
        compose.setContent {
            TvAmbientHost(ambient) {
                Column {
                    TvTextField(value, { value = it }, "Text", focusRequester = a)
                    PillButton("B", {}, focusRequester = b)
                }
            }
        }
        compose.runOnIdle { a.requestFocus() }
        val field = compose.onNode(hasSetTextAction())
        if (isTvContext(InstrumentationRegistry.getInstrumentation().targetContext)) {
            InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_DPAD_CENTER)
            compose.waitForIdle()
        }
        field.performTextInputSelection(TextRange(2))
        compose.waitForIdle()
        check(field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange] == TextRange(2)) { "Before sleep" }
        dream(Intent.ACTION_DREAMING_STARTED)
        compose.runOnIdle { b.requestFocus() }
        wake()
        field.assertIsFocused()
        check(value == "example")
        check(field.fetchSemanticsNode().config[SemanticsProperties.TextSelectionRange] == TextRange(2))
    }
}
