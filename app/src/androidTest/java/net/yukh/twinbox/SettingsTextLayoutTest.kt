package net.yukh.twinbox

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.performClick
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import net.yukh.twinbox.ui.player.PhonePlayerChrome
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

    @Test fun playerActionsStayAccessibleWhenUnfolding() {
        val width = mutableStateOf(320)
        val playing = mutableStateOf(true)
        val details = "1920×1080 · Full HD · 50 FPS · H.264 · В буфере 21,5 с"
        val infoEnabled = mutableStateOf(false)
        var infoClicks = 0
        var timerClicks = 0
        var previousClicks = 0
        compose.setContent {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = constraints.maxWidth.toFloat() / width.value
                CompositionLocalProvider(LocalDensity provides Density(density)) {
                    PhonePlayerChrome(title = "Новости HD", subtitle = "Программа передач ".repeat(12),
                        quality = details, playing = playing.value, isLive = true,
                        onPlayPause = { playing.value = !playing.value }, onBack = {}, onPreviousFile = null, onNextFile = null, onToggleFavorite = {},
                        infoEnabled = infoEnabled.value,
                        onStreamInfo = { infoEnabled.value = !infoEnabled.value; infoClicks++ }, onTimer = { timerClicks++ }, onViewMode = {}, onLastChannel = { previousClicks++ })
                }
            }
        }
        for (dp in listOf(320, 720, 440, 480, 320)) {
            compose.runOnIdle { width.value = dp }
            compose.onNodeWithText("Новости HD").assertIsDisplayed()
            val info = compose.onNodeWithContentDescription(appText(R.string.stream_info)).assertIsDisplayed()
            val wasEnabled = infoEnabled.value
            info.performClick()
            if (wasEnabled) info.assertIsOff() else info.assertIsOn()
            compose.onNodeWithText(details).assertIsDisplayed()
            compose.onNodeWithContentDescription(appText(R.string.pause)).assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription(appText(R.string.play)).assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription(appText(R.string.sleep_timer)).assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription(appText(R.string.previous_channel)).assertIsDisplayed().performClick()
            compose.onNodeWithContentDescription(appText(R.string.video_view_mode)).assertIsDisplayed()
        }
        compose.runOnIdle { assertTrue(infoClicks == 5 && timerClicks == 5 && previousClicks == 5) }
    }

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
