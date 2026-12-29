package net.yukh.twinbox

import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import com.google.zxing.BinaryBitmap
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.*
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.platform.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.util.Locale
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.ui.common.*
import net.yukh.twinbox.ui.settings.*
import net.yukh.twinbox.update.*
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class AboutStageOneTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val tv = isTvContext(context)
    private val ambient = TvAmbient()
    private val preview = ReleaseNotice("27.1.2.999", 351797223, "alpha", 1234567)
    private lateinit var back: OnBackPressedDispatcher

    @Test fun browserFallbackAndFrequency() {
        val intents = mutableListOf<Intent>()
        check(openListing {
            intents.add(it)
            if (it.`package` != null) throw SecurityException()
        })
        check(intents.size == 2 && intents.first().`package` == "com.android.vending")
        check(intents.last().`package` == null && intents.last().hasCategory(Intent.CATEGORY_BROWSABLE))
        check(intents.all { it.dataString == PLAY_URL })
        val prefs = context.getSharedPreferences("stage_one_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        var time = 1_800_000_000_000L
        var count = 0
        val notices = ReleaseNotices(prefs, { true }, {
            count++
            """{"versionName":"27.1.2.999","versionCode":351797223,"channel":"alpha","sizeBytes":1234567}"""
        }, { time })
        try {
            runBlocking {
                notices.setPeriod(0)
                check(notices.refresh() == null && count == 0)
                check(notices.checkNow() == NoticeCheck.AVAILABLE && notices.lastSuccess.value == time)
                notices.setPeriod(NOTICE_DAY / 24)
                time += NOTICE_DAY / 24 - 1
                check(notices.refresh() == preview && count == 1)
                time++
                check(notices.refresh() == preview && count == 2)
                val reopened = ReleaseNotices(prefs, { false })
                check(reopened.frequency.value == NOTICE_DAY / 24 && reopened.lastSuccess.value == time)
            }
        } finally { prefs.edit().clear().commit() }
    }

    private fun verifyCode(url: String) {
        val qr = compose.onNodeWithTag("about-qr").assertIsDisplayed().captureToImage().asAndroidBitmap()
        val pixels = IntArray(qr.width * qr.height)
        qr.getPixels(pixels, 0, qr.width, 0, 0, qr.width, qr.height)
        val source = RGBLuminanceSource(qr.width, qr.height, pixels)
        check(QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source))).text == url)
    }

    private fun checkLabels() {
        val results = mutableListOf<TextLayoutResult>()
        compose.onAllNodes(hasText("", substring = true), useUnmergedTree = true).let { labels ->
            for (i in labels.fetchSemanticsNodes().indices) {
                labels[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(results) }
            }
        }
        check(results.isNotEmpty())
        for (label in results) {
            // Compose rounds the node to whole pixels, while paragraph bounds are floats.
            val end = label.lineCount - 1
            check(label.getLineEnd(end) == label.layoutInput.text.length &&
                label.getLineBottom(end) <= label.size.height + 1f &&
                (0..end).all { !label.isLineEllipsized(it) && label.getLineRight(it) <= label.size.width + 1f }) {
                "${label.layoutInput.text.text} ${label.size}, last line ${label.getLineRight(end)} × ${label.getLineBottom(end)}"
            }
            if (label.layoutInput.style.fontSize.value == 16f) {
                check(label.lineCount <= 2) { label.layoutInput.text.text }
            }
        }
    }

    @Test fun localizedQrAndFocus() {
        var locale by mutableStateOf("ru")
        var notice by mutableStateOf<ReleaseNotice?>(preview)
        compose.setContent {
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            key(locale) {
                val config = Configuration(LocalConfiguration.current).apply { setLocale(Locale.forLanguageTag(locale)) }
                val ctx = remember(locale) { context.createConfigurationContext(config) }
                CompositionLocalProvider(LocalContext provides ctx, LocalConfiguration provides config) {
                    TvAmbientHost(ambient) {
                        PlayAboutScreen(notice, { NoticeCheck.CURRENT }, null) { throw ActivityNotFoundException() }
                    }
                }
            }
        }
        for (lang in listOf("ru", "zh-Hans", "en")) {
            compose.runOnIdle { notice = preview; locale = lang }
            val ctx = context.createConfigurationContext(Configuration(context.resources.configuration).apply {
                setLocale(Locale.forLanguageTag(lang))
            })
            fun text(id: Int) = compose.onNodeWithText(ctx.getString(id))
            fun checkCloseButton(hint: Int) {
                val caption = text(hint).assertIsDisplayed().fetchSemanticsNode().boundsInRoot
                val button = text(R.string.project_link_close).assertIsFocused().fetchSemanticsNode().boundsInRoot
                check(button.top >= caption.bottom)
                check(kotlin.math.abs(button.center.x - caption.center.x) <= 1.5f)
                val density = ctx.resources.displayMetrics.density
                check(button.width <= 144 * density + 1 && button.height >= 48 * density - 1)
            }
            fun focused(id: Int) {
                compose.waitUntil(5000) {
                    compose.onAllNodes(hasText(ctx.getString(id)) and isFocused()).fetchSemanticsNodes().isNotEmpty()
                }
                text(id).assertIsDisplayed()
            }
            focused(R.string.notice_play)
            checkLabels()
            text(R.string.notice_play).performClick()
            if (tv) {
                focused(R.string.project_link_close)
                checkCloseButton(R.string.notice_play_hint)
                verifyCode(PLAY_URL)
                compose.runOnIdle { ambient.onReceive(context, Intent(Intent.ACTION_DREAMING_STARTED)) }
                compose.runOnIdle { ambient.onReceive(context, Intent(Intent.ACTION_DREAMING_STOPPED)) }
                compose.waitUntil(5000) { !ambient.restoring }
                compose.mainClock.advanceTimeBy(5000)
                focused(R.string.project_link_close)
                text(R.string.project_link_close).performClick()
                focused(R.string.notice_play)
                text(R.string.notice_play).performClick()
                focused(R.string.project_link_close)
                compose.runOnIdle { notice = null }
                compose.runOnIdle { back.onBackPressed() }
                focused(R.string.about_check_updates)
            } else {
                text(R.string.notice_open_failed).assertIsDisplayed()
                focused(R.string.notice_play)
                compose.mainClock.advanceTimeBy(3200)
                text(R.string.notice_open_failed).assertDoesNotExist()
            }
            text(R.string.notice_website).performScrollTo().performClick()
            focused(R.string.project_link_close)
            checkCloseButton(R.string.notice_site_hint)
            verifyCode(SITE_URL)
            text(R.string.project_link_close).performClick()
            focused(R.string.notice_website)
        }
    }

    @Test fun offlineReadingAndReturn() {
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            back = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            PlayAboutScreen(null, { NoticeCheck.OFFLINE }, null) { error("Browser opened") }
        }
        for ((id, version) in listOf(R.string.notice_history to BuildConfig.VERSION_NAME,
            R.string.notice_archive to "26.12.26.137")) {
            val row = compose.onNodeWithText(context.getString(id))
            row.performScrollTo().performClick()
            compose.waitUntil(5000) {
                compose.onAllNodesWithText("Twinbox $version").fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Twinbox " + BuildConfig.VERSION_NAME).assertExists()
            compose.onNodeWithText("Twinbox $version").performScrollTo().assertIsDisplayed()
            compose.runOnIdle { back.onBackPressed() }
            compose.waitForIdle()
            row.assertIsDisplayed().assertIsFocused()
        }
    }
}
