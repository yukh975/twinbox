package net.yukh.twinbox

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import net.yukh.twinbox.net.SmbProxy
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import net.yukh.twinbox.ui.home.HomeScreen
import net.yukh.twinbox.ui.settings.AboutScreen
import net.yukh.twinbox.update.*
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class, ExperimentalTestApi::class)
class ReleaseNoticeUiTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val preview = ReleaseNotice("27.01.02.999", 351797223, "alpha")

    @Test fun foregroundCacheAndFailures() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("notice_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        var time = 1_800_000_000_000L
        var count = 0
        val notices = ReleaseNotices(prefs, { true }, {
            when (++count) {
                1 -> """{"versionName":"27.01.02.999","versionCode":351797223,"channel":"alpha"}"""
                2 -> throw IOException()
                3 -> "<html>not found</html>"
                else -> """{"versionName":"26.12.26.137","versionCode":351796361,"channel":"alpha"}"""
            }
        }, { time })
        try {
            runBlocking {
                check(notices.cached() == null && notices.refresh() == preview)
                time += NOTICE_DAY - 1
                check(notices.refresh() == preview && count == 1)
                time++
                check(notices.refresh() == preview && count == 2)
                check(notices.refresh() == preview && count == 2)
                time += NOTICE_DAY
                check(notices.refresh() == preview && count == 3)
                time += NOTICE_DAY
                check(notices.refresh() == null && count == 4)
                check(notices.cached() == null)
            }
        } finally { prefs.edit().clear().commit() }
    }

    private val newer = """{"versionName":"27.01.02.999","versionCode":351797223,"channel":"alpha"}"""
    private val older = """{"versionName":"26.12.26.137","versionCode":351796361,"channel":"alpha"}"""

    @Test fun switchingChannelsDiscardsLateResponsesAndResetsCheckTime() {
        val prefs = context.getSharedPreferences("switching_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val start = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val notices = ReleaseNotices(prefs, { true }, { source ->
            if (source == NoticeSource.PUBLIC) {
                start.countDown()
                check(finish.await(5, TimeUnit.SECONDS))
                newer
            } else newer.replace("alpha", "internal")
        })
        try {
            runBlocking {
                val pending = async(Dispatchers.IO) { notices.refresh() }
                check(start.await(5, TimeUnit.SECONDS))
                notices.setSource(NoticeSource.INTERNAL)
                check(notices.refresh()?.channel == "internal")
                finish.countDown()
                pending.await()
                val reopened = ReleaseNotices(prefs, { false })
                check(reopened.source.value == NoticeSource.INTERNAL)
                check(reopened.available.value?.channel == "internal")
                reopened.setSource(NoticeSource.PUBLIC)
                check(reopened.available.value == null && reopened.lastSuccess.value == 0L)
                check(ReleaseNotices(prefs, { true }, { older }).checkNow() == NoticeCheck.CURRENT)
                check(ReleaseNotices(prefs, { false }).source.value == NoticeSource.PUBLIC)
            }
        } finally {
            finish.countDown()
            prefs.edit().clear().commit()
        }
    }

    @Test fun holdToChooseLocalIndicatorOnTvAndPhone() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("about_source_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val notices = ReleaseNotices(prefs, { true }, { source ->
            if (source == NoticeSource.INTERNAL) newer.replace("alpha", "internal") else older
        })
        notices.setPeriod(0L)
        var checks = 0
        val tv = net.yukh.twinbox.ui.common.isTvContext(context)
        compose.setContent {
            val input = LocalInputModeManager.current
            if (tv) LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            val release by notices.available.collectAsState()
            net.yukh.twinbox.ui.settings.PlayAboutScreen(release, { checks++; notices.checkNow() }, notices)
        }
        fun node(id: Int) = compose.onNodeWithText(context.getString(id))
        val installed = compose.onNodeWithText(context.getString(R.string.notice_installed, BuildConfig.VERSION_NAME), substring = true)
        val button = node(R.string.about_check_updates)
        val badge = compose.onNodeWithText("INTERNAL", substring = true)
        fun holdButton() {
            if (tv) {
                button.assertIsFocused().performKeyInput { keyDown(Key.DirectionCenter) }
                compose.mainClock.advanceTimeBy(1500)
                node(R.string.notice_source).assertIsDisplayed()
                compose.onRoot().performKeyInput { keyUp(Key.DirectionCenter) }
            } else button.performTouchInput { longClick() }
        }
        installed.assertHasNoClickAction()
        badge.assertDoesNotExist()
        if (tv) {
            compose.waitForIdle()
            button.assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
            compose.onNodeWithContentDescription(context.getString(R.string.back_164))
                .assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        }
        holdButton()
        compose.runOnIdle { check(checks == 0) }
        node(R.string.notice_source).assertIsDisplayed()
        if (tv) {
            node(R.string.notice_public).assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
            node(R.string.notice_internal).assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        } else node(R.string.notice_internal).performClick()
        badge.assertIsDisplayed()
        check(ReleaseNotices(prefs, { false }).source.value == NoticeSource.INTERNAL)
        if (tv) {
            button.assertIsFocused().performKeyInput { pressKey(Key.DirectionCenter) }
        } else button.performClick()
        compose.waitUntil(5000) { notices.available.value?.channel == "internal" }
        node(R.string.notice_play).assertExists()
        holdButton()
        compose.runOnIdle { check(checks == 1) }
        node(R.string.notice_public).performClick()
        badge.assertDoesNotExist()
        node(R.string.notice_play).assertDoesNotExist()
        check(notices.source.value == NoticeSource.PUBLIC && notices.frequency.value == 0L)
        prefs.edit().clear().commit()
    }

    @Test fun internalBadgeSurvivesUpdateAndReentry() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("badge_return", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val repo = (context.applicationContext as TwinboxApp).repo
        val internal = newer.replace("alpha", "internal")
        var response = older.replace("alpha", "internal")
        val notices = ReleaseNotices(prefs, { true }, { source ->
            check(source == NoticeSource.INTERNAL)
            response
        })
        notices.setSource(NoticeSource.INTERNAL)
        val badge = compose.onNodeWithText("INTERNAL", substring = true)
        val card = compose.onNodeWithTag("section-about")
        val store = compose.onNodeWithText(context.getString(R.string.notice_play))
        val installed = compose.onNodeWithText(context.getString(R.string.notice_installed, BuildConfig.VERSION_NAME), substring = true)
        val checkButton = compose.onNodeWithText(context.getString(R.string.about_check_updates))
        val back = compose.onNodeWithContentDescription(context.getString(R.string.back_164))
        var compact by mutableStateOf(false)
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            val release = notices.available.collectAsState()
            Box(if (compact) Modifier.sizeIn(maxWidth = 480.dp, maxHeight = 300.dp) else Modifier) {
                AppNavHost(repo, remember { SmbProxy() }, remember { UpdateChecker(context) },
                    release = { release.value }, checkRelease = notices::checkNow, notices = notices)
            }
        }
        fun open() {
            card.performScrollTo().performClick()
            compose.waitForIdle()
        }
        fun verify() {
            check(notices.source.value == NoticeSource.INTERNAL)
            installed.assertIsDisplayed().assertTextContains("INTERNAL", substring = true)
            badge.assertIsDisplayed()
        }
        try {
            open()
            verify()
            response = internal
            checkButton.performClick()
            compose.waitUntil(5000) { notices.available.value != null }
            store.assertExists()
            verify()
            back.performClick()
            repeat(3) {
                open()
                store.assertIsFocused()
                verify()
                back.performClick()
            }
            compose.runOnIdle { compact = true }
            open()
            store.assertIsFocused()
            verify()
            compose.onNodeWithText(context.getString(R.string.notice_website)).performScrollTo()
            verify()
            response = older.replace("alpha", "internal")
            checkButton.performScrollTo().performClick()
            compose.waitUntil(5000) { notices.available.value == null }
            verify()
            back.performClick()
            open()
            verify()
            compose.runOnIdle { notices.setSource(NoticeSource.PUBLIC) }
            badge.assertDoesNotExist()
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun manualCheckIgnoresCooldownAndKeepsLastSuccessOffline() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("manual_notice_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        var count = 0
        var online = true
        val notices = ReleaseNotices(prefs, { online }, {
            when (++count) {
                1 -> older
                2 -> newer
                3 -> throw IOException()
                4 -> "<html>offline</html>"
                else -> older
            }
        }, { 1_800_000_000_000L })
        try {
            runBlocking {
                check(notices.refresh() == null && count == 1)
                check(notices.checkNow() == NoticeCheck.AVAILABLE && count == 2)
                check(notices.checkNow() == NoticeCheck.FAILED && count == 3)
                check(notices.checkNow() == NoticeCheck.FAILED && count == 4)
                check(notices.available.value == preview)
                online = false
                check(notices.checkNow() == NoticeCheck.OFFLINE && count == 4)
                val reopened = ReleaseNotices(prefs, { false }, { error("Unexpected network request") })
                check(reopened.available.value == preview)
                check(reopened.checkNow() == NoticeCheck.OFFLINE)
                check(reopened.available.value == preview)
                online = true
                check(notices.checkNow() == NoticeCheck.CURRENT && count == 5)
                check(notices.available.value == null && notices.cached() == null)
            }
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun installedVersionClearsCachedIndicatorOnOfflineStart() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("notice_upgrade_test", Context.MODE_PRIVATE)
        val code = BuildConfig.VERSION_CODE
        val version = "27.1.2.${code - 351_796_224}"
        val cached = """{"versionName":"$version","versionCode":$code,"channel":"alpha"}"""
        check(decodeNotice(cached)?.versionCode == code)
        prefs.edit().clear().putString("published", cached).commit()
        try {
            val afterInstall = ReleaseNotices(prefs, { false }, { error("Unexpected request") })
            check(afterInstall.available.value == null)
            check(afterInstall.cached() == null)
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun manualResultWinsOverSlowAutomaticResponse() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val prefs = context.getSharedPreferences("notice_overlap_test", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        val started = CountDownLatch(1)
        val finish = CountDownLatch(1)
        val count = AtomicInteger()
        val notices = ReleaseNotices(prefs, { true }, {
            if (count.incrementAndGet() == 1) {
                started.countDown()
                check(finish.await(10, TimeUnit.SECONDS))
                older
            } else newer
        })
        try {
            runBlocking {
                val automatic = async(Dispatchers.IO) { notices.refresh() }
                try {
                    check(started.await(5, TimeUnit.SECONDS))
                    check(notices.checkNow() == NoticeCheck.AVAILABLE)
                } finally { finish.countDown() }
                check(automatic.await() == preview)
                check(notices.available.value == preview && notices.cached() == preview)
            }
        } finally { prefs.edit().clear().commit() }
    }

    @Test fun manualCheckKeepsFocusAndUsesOnePlayButton() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val repo = (context.applicationContext as TwinboxApp).repo
        var notice by mutableStateOf<ReleaseNotice?>(null)
        val pending = CompletableDeferred<NoticeCheck>()
        var calls = 0
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            AboutScreen(repo, notice, checkRelease = {
                when (++calls) {
                    1 -> pending.await().also { notice = preview }
                    2 -> NoticeCheck.OFFLINE
                    3 -> NoticeCheck.FAILED
                    else -> NoticeCheck.CURRENT.also { notice = null }
                }
            }) { error("Unexpected APK updater") }
        }
        fun node(id: Int) = compose.onNodeWithText(context.getString(id))
        val button = node(R.string.about_check_updates)
        val store = node(R.string.notice_play)
        val busy = node(R.string.notice_checking)
        compose.waitUntil(5000) {
            compose.onAllNodes(hasText(context.getString(R.string.about_check_updates)) and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        store.assertDoesNotExist()
        button.performKeyInput { pressKey(Key.DirectionCenter) }
        busy.assertIsFocused().assertIsNotEnabled().performKeyInput { pressKey(Key.DirectionCenter) }
        compose.runOnIdle { check(calls == 1); pending.complete(NoticeCheck.AVAILABLE) }
        button.assertIsEnabled().assertIsFocused()
        val found = compose.onNodeWithText(context.getString(R.string.notice_found, preview.versionName))
        found.assertIsDisplayed()
        store.assertIsDisplayed()
        compose.mainClock.advanceTimeBy(3200)
        found.assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.notice_available_version, preview.versionName)).assertIsDisplayed()
        store.assertIsDisplayed()
        for (message in listOf(R.string.notice_offline, R.string.notice_failed, R.string.notice_current)) {
            button.assertIsFocused().performClick()
            node(message).assertIsDisplayed()
            button.assertIsEnabled().assertIsFocused()
            compose.mainClock.advanceTimeBy(2000)
            node(message).assertIsDisplayed()
            compose.mainClock.advanceTimeBy(1200)
            node(message).assertDoesNotExist()
            button.assertIsFocused()
            if (message == R.string.notice_current) store.assertDoesNotExist() else store.assertIsDisplayed()
        }
    }

    @Test fun pulsingIconDoesNotMoveFocusOrResizeHome() {
        assumeTrue(BuildConfig.GOOGLE_PLAY)
        val repo = (context.applicationContext as TwinboxApp).repo
        var notice by mutableStateOf<ReleaseNotice?>(null)
        var about by mutableStateOf(false)
        compose.setContent {
            val input = LocalInputModeManager.current
            LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
            if (about) AboutScreen(repo, notice, { error("Unexpected check") }) { error("APK updater opened") }
            else HomeScreen(repo, {}, {}, {}, {}, {}, {}, { about = true }, {},
                onLinkConsumed = {}, onImported = {}, onResumeFile = { _, _ -> }, release = { notice })
        }
        val card = compose.onNodeWithTag("section-about")
        val label = context.getString(R.string.notice_new, preview.versionName)
        val marker = compose.onNode(hasStateDescription(label), useUnmergedTree = true)
        marker.assertDoesNotExist()
        // Initial restoration retries after layout. Navigate from the focused first item.
        compose.waitUntil(5000) {
            compose.onAllNodes(hasTestTag("section-tv") and isFocused()).fetchSemanticsNodes().isNotEmpty()
        }
        card.performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        compose.waitForIdle()
        val before = card.assertIsFocused().fetchSemanticsNode().boundsInRoot
        compose.runOnIdle { notice = preview }
        marker.assertIsDisplayed()
        check(before == card.assertIsFocused().fetchSemanticsNode().boundsInRoot)
        compose.onNodeWithText(context.getString(R.string.twinbox_update_available)).assertDoesNotExist()
        compose.runOnIdle { notice = null }
        marker.assertDoesNotExist()
        card.assertIsFocused()
        compose.runOnIdle { notice = preview }
        card.assertIsFocused().performClick()
        val version = context.getString(R.string.notice_available_version, preview.versionName)
        compose.onNodeWithText(version).assertIsDisplayed()
        compose.waitUntil(5000) {
            compose.onAllNodes(hasText(context.getString(R.string.notice_play)) and isFocused())
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText(context.getString(R.string.notice_history)).assertExists()
        compose.onNodeWithText(context.getString(R.string.notice_alpha)).assertExists()
        compose.runOnIdle { about = false }
        compose.onNodeWithTag("section-about").performScrollTo()
        marker.assertIsDisplayed()
        compose.onNodeWithTag("section-about").performClick()
        compose.runOnIdle { notice = preview.copy(channel = "production") }
        compose.onNodeWithText(context.getString(R.string.notice_alpha)).assertDoesNotExist()
        compose.runOnIdle { notice = null }
        compose.onNodeWithText(version).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.notice_play)).assertDoesNotExist()
        compose.onNodeWithText(context.getString(R.string.about_check_updates)).assertIsFocused()
    }
}
