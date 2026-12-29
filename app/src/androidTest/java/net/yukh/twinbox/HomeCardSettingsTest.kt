package net.yukh.twinbox

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import net.yukh.twinbox.data.*
import net.yukh.twinbox.iptv.Epg
import net.yukh.twinbox.iptv.Program
import net.yukh.twinbox.iptv.TvChannel
import net.yukh.twinbox.ui.common.isTvContext
import net.yukh.twinbox.ui.home.HomeScreen
import org.junit.Rule
import org.junit.Test

class HomeCardSettingsTest {
    @get:Rule val compose = createComposeRule()

    @Test fun resizeAndHideDetailsOnAllHomeShelves() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            val repo = AppRepo(context, scope)
            @Suppress("UNCHECKED_CAST")
            fun <T> flow(name: String) = AppRepo::class.java.getDeclaredField(name)
                .apply { isAccessible = true }.get(repo) as MutableStateFlow<T>
            val state = flow<AppState>("_state")
            val folder = Share("test", "Folder server", "nas.invalid", "Films")
            val fav = TvChannel("fav", "Favorite fixture", "", "Sports fixture")
            val recent = TvChannel("recent", "Recent fixture", "", "News fixture")
            val titles = listOf("Series fixture", fav.name, recent.name)
            val details = listOf(folder.host, fav.group, recent.group, "Live fixture")
            state.value = AppState(shares = listOf(folder), favorites = listOf(favoriteKey(folder.id, titles[0])),
                favoriteChannels = listOf(fav.name), recentChannels = listOf(recent.name))
            flow<List<TvChannel>>("_channels").value = listOf(fav, recent)
            flow<Epg>("_epg").value = Epg(mapOf(fav.name.lowercase() to listOf(Program(0, Long.MAX_VALUE, details.last()))))
            compose.waitUntil(5000) { repo.channels.value.size == 2 && repo.epg.value.channels.isNotEmpty() }
            compose.setContent {
                HomeScreen(repo, {}, {}, {}, {}, {}, {}, {}, {}, onLinkConsumed = {}, onImported = {},
                    onResumeFile = { _, _ -> })
            }
            fun sizes(percent: Int, captions: Boolean) = run {
                compose.runOnIdle { state.value = state.value.copy(cardSize = percent, cardCaptions = captions) }
                compose.waitForIdle()
                val cards = titles.map { compose.onNode(hasText(it) and hasClickAction()).fetchSemanticsNode().size }
                val visible = details.filter { compose.onAllNodesWithText(it, substring = true).fetchSemanticsNodes().isNotEmpty() }
                android.util.Log.i("HomeCards", "size=$percent captions=$captions cards=$cards details=$visible")
                check(visible == if (captions) details else emptyList()) { "captions=$captions, visible=$visible" }
                if (!isTvContext(context)) check(cards.map { it.height }.distinct().size == 1)
                cards
            }
            val clock = compose.onNodeWithTag("home-clock")
            if (isTvContext(context)) clock.assertIsDisplayed() else clock.assertDoesNotExist()
            compose.runOnIdle { state.value = state.value.copy(showClock = false) }
            clock.assertDoesNotExist()
            val normal = sizes(100, true)
            val small = sizes(80, true)
            val large = sizes(125, true)
            val simple = sizes(80, false)
            for (i in titles.indices) {
                check(small[i].width < normal[i].width && normal[i].width < large[i].width)
                check(small[i].height < normal[i].height && normal[i].height < large[i].height)
                check(simple[i].height < small[i].height)
            }
            check(sizes(100, true) == normal)
        } finally {
            scope.cancel()
        }
    }
}
