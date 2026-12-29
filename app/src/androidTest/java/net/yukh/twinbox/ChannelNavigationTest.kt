package net.yukh.twinbox

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.data.AppState
import net.yukh.twinbox.data.HomeSection
import net.yukh.twinbox.data.ResumeCard
import net.yukh.twinbox.data.Share
import net.yukh.twinbox.data.favoriteKey
import net.yukh.twinbox.data.resumeKey
import net.yukh.twinbox.ui.home.HomeScreen
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.iptv.ALL_CHANNELS
import net.yukh.twinbox.ui.iptv.ChannelListScreen
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)
class ChannelNavigationTest {
    @get:Rule val compose = createComposeRule()

    @Test fun singleDownFromHomeOpensFavoritesThenRecentOnTv() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(isTvContext(context))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        try {
            val favorite = TvChannel("fav", "Favorite fixture", "")
            val recent = TvChannel("recent", "Recent fixture", "")
            // Supply channels without writing a playlist or viewing history to disk.
            @Suppress("UNCHECKED_CAST")
            fun <T> flow(name: String) = AppRepo::class.java.getDeclaredField(name)
                .apply { isAccessible = true }.get(repo) as MutableStateFlow<T>
            val state = flow<AppState>("_state")
            state.value = AppState(favoriteChannels = listOf(favorite.name), recentChannels = listOf(recent.name))
            val other = TvChannel("other", "Second fixture", "")
            flow<List<TvChannel>>("_channels").value = listOf(favorite, recent, other)
            compose.waitUntil(5000) { repo.channels.value.size == 3 }
            compose.setContent {
                val input = LocalInputModeManager.current
                LaunchedEffect(input) { input.requestInputMode(InputMode.Keyboard) }
                HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {}, onLinkConsumed = {}, onImported = {},
                    onResumeFile = { _, _ -> })
            }
            compose.waitUntil(5000) {
                compose.onAllNodes(hasTestTag("section-tv") and isFocused()).fetchSemanticsNodes().isNotEmpty()
            }
            fun down(from: SemanticsMatcher, to: SemanticsMatcher) {
                compose.onNode(from).assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
                compose.waitForIdle()
                compose.onNode(to).assertIsFocused().assertIsDisplayed()
            }
            val about = hasTestTag("section-about")
            fun focusAbout() {
                compose.onNode(about).performScrollTo()
                    .performSemanticsAction(SemanticsActions.RequestFocus)
                compose.waitForIdle()
            }
            focusAbout()
            down(about, hasText(favorite.name))
            down(hasText(favorite.name), hasText(recent.name))
            focusAbout()
            compose.runOnIdle { state.value = state.value.copy(favoriteChannels = emptyList()) }
            down(about, hasText(recent.name))

            val file = "Resume fixture.mp4"
            val share = Share("test", "Share", "nas.invalid", "Films")
            val key = resumeKey(share.id, file)
            val withResume = AppState(
                shares = listOf(share), resumeCard = ResumeCard(key, 1L), resume = mapOf(key to 60000L),
                favorites = (1..8).map { favoriteKey(share.id, "Folder $it") },
                favoriteChannels = listOf(favorite.name, other.name),
                recentChannels = listOf(recent.name, other.name),
            )
            fun checkAfterResume(data: AppState, first: String) {
                focusAbout()
                compose.runOnIdle { state.value = data }
                down(about, hasText(file))
                down(hasText(file), hasText(first))
            }
            checkAfterResume(withResume, "Folder 1")
            val resume = hasText(file)
            val close = hasContentDescription(appText(R.string.hide_resume_card))
            fun up(from: SemanticsMatcher, to: SemanticsMatcher) {
                compose.onNode(from).assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
                compose.waitForIdle()
                compose.onNode(to).assertIsFocused().assertIsDisplayed()
            }
            up(hasText("Folder 1"), resume)
            up(resume, about)
            // Change the origin on every pass. Both controls must return to the same menu tile.
            for (id in listOf("dlna", "link", "settings", "about")) {
                val origin = hasTestTag("section-$id")
                compose.onNode(origin).performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
                down(origin, resume)
                up(resume, origin)
                down(origin, resume)
                compose.onNode(resume).performKeyInput { pressKey(Key.DirectionRight) }
                up(close, origin)
                down(origin, resume)
                down(resume, hasText("Folder 1"))
                up(hasText("Folder 1"), resume)
                up(resume, origin)
            }
            down(about, resume)
            compose.onNodeWithText(file).assertIsFocused().performKeyInput { pressKey(Key.DirectionRight) }
            down(close, hasText("Folder 1"))
            repeat(6) { i ->
                compose.onNodeWithText("Folder ${i + 1}").assertIsFocused()
                    .performKeyInput { pressKey(Key.DirectionRight) }
            }
            compose.onNodeWithText("Folder 7").assertIsFocused()
                .performKeyInput { pressKey(Key.DirectionUp) }
            down(hasText(file), hasText("Folder 1"))
            checkAfterResume(withResume.copy(favorites = emptyList()), favorite.name)
            checkAfterResume(withResume.copy(favorites = emptyList(), favoriteChannels = emptyList()), recent.name)

            focusAbout()
            val reordered = withResume.copy(
                shelfOrder = listOf(HomeSection.RECENT, HomeSection.FAVORITES, HomeSection.CONTINUE, HomeSection.FOLDERS),
                cardSize = 80, cardCaptions = false, showClock = false,
            )
            compose.runOnIdle { state.value = reordered }
            focusAbout()
            down(about, hasText(recent.name))
            down(hasText(recent.name), hasText(favorite.name))
            down(hasText(favorite.name), resume)
            compose.onNode(resume).performKeyInput { pressKey(Key.DirectionRight) }
            up(close, hasText(favorite.name))
            up(hasText(favorite.name), hasText(recent.name))
            up(hasText(recent.name), about)
            compose.runOnIdle {
                state.value = reordered.copy(hiddenSections = setOf(HomeSection.FAVORITES), favorites = emptyList())
            }
            down(about, hasText(recent.name))
            down(hasText(recent.name), resume)
            up(resume, hasText(recent.name))
            up(hasText(recent.name), about)
        } finally { scope.cancel() }
    }

    @Test fun categoriesWrapThroughRefreshAndSearchOnTv() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assumeTrue(isTvContext(context))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        val previous = repo.state.value.channelGroup
        try {
            val fixture = (1..35).map { TvChannel("id-$it", "Channel $it", "", "Group $it") }
            val last = fixture.last()
            repo.rememberTvCategory(last.group)
            val field = AppRepo::class.java.getDeclaredField("_channels").apply { isAccessible = true }
            @Suppress("UNCHECKED_CAST")
            (field.get(repo) as MutableStateFlow<List<TvChannel>>).value = fixture
            compose.waitUntil(5000) { repo.channels.value.size == fixture.size }
            compose.setContent { ChannelListScreen(repo, { error("Unexpected refresh") }, { error("Unexpected playback") }) }

            val first = hasText(appText(R.string.all_channels))
            val refresh = hasText(appText(R.string.refresh))
            val search = SemanticsMatcher.keyIsDefined(SemanticsProperties.EditableText)
            fun step(from: SemanticsMatcher, key: Key, to: SemanticsMatcher) {
                compose.onNode(from).assertIsFocused().performKeyInput { pressKey(key) }
                compose.waitForIdle()
                compose.onNode(to).assertIsFocused().assertIsDisplayed()
            }
            step(hasText(last.name), Key.DirectionLeft, hasText(last.group))
            repeat(2) {
                step(hasText(last.group), Key.DirectionDown, refresh)
                step(refresh, Key.DirectionDown, search)
                step(search, Key.DirectionDown, first)
                check(repo.state.value.channelGroup == ALL_CHANNELS)
                step(first, Key.DirectionUp, search)
                step(search, Key.DirectionUp, refresh)
                step(refresh, Key.DirectionUp, hasText(last.group))
            }
        } finally {
            repo.rememberTvCategory(previous)
            scope.cancel()
        }
    }
}
