package net.yukh.twinbox

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.settings.SettingsRow
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SettingsTextLayoutTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun settingsTitleAndStatusWrapOnNarrowPhones() {
        assumeFalse(isTvContext(InstrumentationRegistry.getInstrumentation().targetContext))
        val title = "Обновить плейлисты и программу"
        val status = "Не удалось обновить программу передач. Проверьте адрес источника и подключение к сети."
        compose.setContent {
            Box(Modifier.width(240.dp)) {
                SettingsRow(title, status) {}
            }
        }

        for (text in listOf(title, status)) {
            val result = mutableListOf<TextLayoutResult>()
            compose.onNodeWithText(text, useUnmergedTree = true)
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(result) }
            val layout = result.single()
            assertTrue(text, layout.lineCount > 1)
            assertFalse(text, layout.hasVisualOverflow)
        }
    }
}
