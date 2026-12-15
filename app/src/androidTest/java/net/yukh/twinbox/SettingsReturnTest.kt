package net.yukh.twinbox

import androidx.compose.material3.Text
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
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class SettingsReturnTest {
    @get:Rule val compose = createComposeRule()

    @Test fun restoreExactRowAfterNavigation() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TwinboxApp
        lateinit var nav: NavHostController
        val destinations = listOf(
            Routes.IPTV_BUFFER to R.string.iptv_buffer,
            Routes.IPTV_OPTIONS to R.string.iptv_options,
            Routes.AUDIO_LANGUAGE to R.string.preferred_audio,
            Routes.SMB_BUFFER to R.string.smb_file_buffer,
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
                composable(Routes.SETTINGS) { SettingsScreen(app.repo, nav) {} }
                for ((route, _) in destinations) composable(route) { Text("child") }
            }
        }
        for ((route, title) in destinations) {
            val label = appText(title)
            compose.onNode(hasScrollToIndexAction()).performScrollToNode(hasText(label))
            val row = compose.onNodeWithText(label)
            row.performSemanticsAction(SemanticsActions.RequestFocus)
            row.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
            compose.onNodeWithText("child").assertIsDisplayed()
            compose.runOnIdle {
                check(nav.currentDestination?.route == route)
                nav.popBackStack()
            }
            compose.waitForIdle()
            row.assertIsDisplayed().assertIsFocused()
        }
    }
}
