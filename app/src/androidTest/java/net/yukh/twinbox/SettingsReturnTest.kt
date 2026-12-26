package net.yukh.twinbox

import androidx.compose.material3.Text
import net.yukh.twinbox.ui.common.ScreenScaffold
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.settings.SettingsScreen
import net.yukh.twinbox.ui.settings.SettingsDetail
import net.yukh.twinbox.ui.settings.SettingsPage
import net.yukh.twinbox.ui.settings.IptvOptions
import net.yukh.twinbox.ui.settings.EpgScreen
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SettingsReturnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun backClosesOnlyTheCurrentOption() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TwinboxApp
        var leftSettings = false
        compose.setContent {
            androidx.activity.compose.BackHandler { leftSettings = true }
            IptvOptions(app.repo)
        }
        compose.onNodeWithText(appText(R.string.reconnect_count)).performClick()
        compose.onNodeWithText(appText(R.string.iptv_options)).assertDoesNotExist()
        val back = compose.onNodeWithContentDescription(appText(R.string.back_164))
        back.performClick()
        compose.onNodeWithText(appText(R.string.iptv_options)).assertIsDisplayed()
        compose.runOnIdle { check(!leftSettings) }
        back.performClick()
        compose.runOnIdle { check(leftSettings) }
    }

    @Test fun backFromGuideDoesNotSaveDraft() {
        var exits = 0
        compose.setContent {
            androidx.activity.compose.BackHandler { exits++ }
            EpgScreen("", onSave = { error("Back must not save") }, onBack = { exits++ })
        }
        if (net.yukh.twinbox.ui.common.isTvContext(InstrumentationRegistry.getInstrumentation().targetContext)) {
            compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        }
        compose.onNode(hasSetTextAction()).performTextInput("https://example.invalid/guide")
        compose.onNodeWithContentDescription(appText(R.string.back_164)).assertIsDisplayed().performClick()
        compose.runOnIdle { check(exits == 1) }
    }

    @Test fun restoreExactRowAfterNavigation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TwinboxApp
        lateinit var nav: NavHostController
        val destinations = listOf(
            Routes.LANGUAGE to R.string.app_language,
            Routes.SMB_SORT to R.string.smb_sort,
            Routes.IPTV_BUFFER to R.string.iptv_buffer,
            Routes.IPTV_OPTIONS to R.string.iptv_options,
            Routes.AUDIO_LANGUAGE to R.string.preferred_audio,
            Routes.SMB_BUFFER to R.string.smb_file_buffer,
            Routes.WATCHED_THRESHOLD to R.string.watched_threshold,
            Routes.STORAGE to R.string.storage_title,
            Routes.BACKUP to R.string.backup,
        )
        compose.setContent {
            val manager = androidx.compose.ui.platform.LocalInputModeManager.current
            androidx.compose.runtime.LaunchedEffect(manager) {
                manager.requestInputMode(androidx.compose.ui.input.InputMode.Keyboard)
            }
            nav = rememberNavController()
            NavHost(nav, startDestination = Routes.SETTINGS) {
                composable(Routes.SETTINGS) { SettingsScreen(nav) }
                for (page in SettingsPage.entries) composable(page.route) {
                    SettingsDetail(page, app.repo, nav, {}) {}
                }
                for ((route, _) in destinations) composable(route) { ScreenScaffold("child", showBack = true) { Text(route) } }
            }
        }
        for ((route, title) in destinations) {
            val page = when (route) {
                Routes.LANGUAGE -> SettingsPage.GENERAL
                Routes.SMB_SORT -> SettingsPage.FILES
                Routes.IPTV_BUFFER, Routes.IPTV_OPTIONS -> SettingsPage.TV
                Routes.STORAGE, Routes.BACKUP -> SettingsPage.DATA
                else -> SettingsPage.PLAYER
            }
            val card = compose.onNodeWithTag("section-${page.route}")
            card.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
            card.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            val label = appText(title)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            val row = compose.onNodeWithText(label)
            row.performSemanticsAction(SemanticsActions.RequestFocus)
            row.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.onNodeWithText("child").assertIsDisplayed()
            compose.runOnIdle {
                check(nav.currentDestination?.route == route)
            }
            compose.onNodeWithContentDescription(appText(R.string.back_164)).assertIsDisplayed().performClick()
            compose.waitForIdle()
            row.assertIsDisplayed().assertIsFocused()
            compose.onNodeWithContentDescription(appText(R.string.back_164)).performClick()
            compose.waitForIdle()
            card.assertIsDisplayed().assertIsFocused()
        }
    }
}
