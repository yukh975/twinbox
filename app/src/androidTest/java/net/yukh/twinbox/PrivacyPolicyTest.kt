package net.yukh.twinbox

import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import net.yukh.twinbox.ui.settings.AboutScreen
import net.yukh.twinbox.update.ReleaseNotice
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class PrivacyPolicyTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var back: OnBackPressedDispatcher

    private fun openPolicy(withNotice: Boolean) {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val repo = (context.applicationContext as TwinboxApp).repo
        val notice = if (withNotice) ReleaseNotice("27.1.2.999", 351797223, "alpha") else null
        val blocked = object : UriHandler {
            override fun openUri(uri: String) = error("Unexpected browser request")
        }
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            CompositionLocalProvider(LocalUriHandler provides blocked) {
                AboutScreen(repo, notice, { error("Unexpected check") }) { error("Unexpected updater") }
            }
        }
        waitForFocus(if (withNotice) R.string.notice_play else R.string.about_check_updates)
        val policy = compose.onNodeWithText(context.getString(R.string.privacy_policy))
        if (withNotice) policy.performScrollTo().performClick()
        else {
            repeat(2) { compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) } }
            policy.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        }
        compose.onNodeWithText(context.getString(R.string.privacy_intro)).assertIsDisplayed()
        compose.waitUntil(5000) {
            compose.onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
    }

    private fun waitForFocus(text: Int) {
        compose.waitUntil(5000) {
            compose.onAllNodes(hasText(context.getString(text)) and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(context.getString(text)).assertIsDisplayed()
    }

    @Test fun remoteReachesLastParagraphAndReturnsToPolicy() {
        openPolicy(false)
        val first = compose.onNodeWithText(context.getString(R.string.privacy_intro))
        val last = compose.onNodeWithText(context.getString(R.string.privacy_contact))
        last.assertIsNotDisplayed()
        fun press(key: Key) {
            compose.onNode(isFocused()).performKeyInput { pressKey(key) }
            compose.waitForIdle()
        }
        press(Key.DirectionDown)
        first.assertIsNotDisplayed()
        press(Key.DirectionUp)
        first.assertIsDisplayed()
        repeat(20) { if (!last.isDisplayed()) press(Key.PageDown) }
        last.assertIsDisplayed()
        compose.runOnIdle { back.onBackPressed() }
        waitForFocus(R.string.privacy_policy)
    }

    @Test fun swipeAndHeaderBackWithReleaseNotice() {
        openPolicy(true)
        val intro = compose.onNodeWithText(context.getString(R.string.privacy_intro))
        compose.onNode(hasScrollAction()).performTouchInput { swipeUp() }
        intro.assertIsNotDisplayed()
        compose.onNodeWithContentDescription(context.getString(R.string.back_164)).performClick()
        waitForFocus(R.string.privacy_policy)
        compose.onNodeWithText(context.getString(R.string.notice_play)).assertExists()
    }
}
