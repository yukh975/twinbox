package net.yukh.twinbox

import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import net.yukh.twinbox.data.AppRepo
import net.yukh.twinbox.iptv.*
import net.yukh.twinbox.ui.iptv.GuideScreen
import net.yukh.twinbox.ui.iptv.ReminderObserver
import net.yukh.twinbox.ui.common.isTvContext
import org.junit.Rule
import org.junit.Test

class GuideReminderTest {
    @get:Rule val compose = createComposeRule()

    @Test fun missedReminderOpensCurrentChannelOnlyOnRequest() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        val channel = TvChannel("old", "Test Nature", "")
        val moved = channel.copy(id = "new")
        val now = System.currentTimeMillis()
        val first = Reminder(channel, Program(now - 1_200_000, now + 60_000, "First"))
        val second = Reminder(channel, Program(now - 60_000, now + 120_000, "Second"))
        val played = mutableListOf<TvChannel>()
        try {
            @Suppress("UNCHECKED_CAST")
            val channels = AppRepo::class.java.getDeclaredField("_channels")
                .apply { isAccessible = true }.get(repo) as MutableStateFlow<List<TvChannel>>
            channels.value = listOf(moved)
            compose.setContent { ReminderObserver(repo) { played.add(it) } }
            compose.runOnIdle {
                Reminders.change(context, first, true)
                Reminders.change(context, second, true)
                Reminders.refresh(context)
            }
            compose.onNodeWithText("First").assertIsDisplayed()
            val watch = compose.onNodeWithText(appText(R.string.watch_150))
            if (isTvContext(context)) watch.assertIsFocused()
            compose.runOnIdle { check(played.isEmpty()) }
            watch.performClick()
            compose.waitUntil(3000) { !Reminders.contains(context, first) }
            compose.onNodeWithText("Second").assertIsDisplayed()
            compose.onNodeWithText(appText(R.string.close)).performClick()
            compose.runOnIdle {
                check(!Reminders.contains(context, second))
                check(played == listOf(moved))
            }
        } finally {
            inst.runOnMainSync {
                Reminders.change(context, first, false)
                Reminders.change(context, second, false)
            }
            scope.cancel()
        }
    }

    @Test fun unacknowledgedPromptExpiresWithProgramme() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        val repo = (context.applicationContext as TwinboxApp).repo
        compose.setContent { ReminderObserver(repo) { error("Unexpected automatic playback") } }
        val item = compose.runOnIdle {
            val now = System.currentTimeMillis()
            Reminder("Fixture", "Short programme", now - 1000, now + 2000).also {
                Reminders.change(context, it, true)
            }
        }
        try {
            compose.onNodeWithText(item.title).assertIsDisplayed()
            compose.waitUntil(6000) { !Reminders.contains(context, item) }
            compose.onNodeWithText(item.title).assertDoesNotExist()
        } finally {
            inst.runOnMainSync { Reminders.change(context, item, false) }
        }
    }

    @Test fun notificationOnlyOpensWithAnIssuedTicket() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val context = inst.targetContext
        org.junit.Assume.assumeTrue(Reminders.allowed(context))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        val channel = TvChannel("id", "Notification test", "")
        val now = System.currentTimeMillis()
        val item = Reminder(channel, Program(now - 60000, now + 120000, "Test program"))
        val played = java.util.concurrent.CopyOnWriteArrayList<TvChannel>()
        try {
            inst.runOnMainSync {
                Reminders.change(context, item, true)
                Reminders.refresh(context, visible = false)
                Reminders.open(context, Reminders.openIntent(context, "unknown"))
                check(Reminders.requested == null)
                val stored = context.getSharedPreferences("programme-reminders", 0).getString(item.key, null)!!
                val ticket = org.json.JSONObject(stored).getString("ticket")
                Reminders.open(context, Reminders.openIntent(context, ticket))
                check(Reminders.requested == item)
            }
            val manager = context.getSystemService(android.app.NotificationManager::class.java)!!
            compose.waitUntil(3000) { manager.activeNotifications.any { it.tag == item.key && it.notification.contentIntent != null } }
            compose.setContent { ReminderObserver(repo) { played.add(it) } }
            compose.waitForIdle()
            @Suppress("UNCHECKED_CAST")
            val channels = AppRepo::class.java.getDeclaredField("_channels")
                .apply { isAccessible = true }.get(repo) as MutableStateFlow<List<TvChannel>>
            channels.value = listOf(channel)
            compose.waitUntil(3000) { played.size == 1 }
            check(played.single() == channel)
            compose.runOnIdle { check(!Reminders.contains(context, item) && Reminders.requested == null) }
        } finally {
            inst.runOnMainSync { Reminders.change(context, item, false) }
            scope.cancel()
        }
    }

    @Test fun marksOnlyScheduledProgramAndClearsOnCancel() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repo = AppRepo(context, scope)
        @Suppress("UNCHECKED_CAST")
        fun <T> flow(name: String) = AppRepo::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.get(repo) as MutableStateFlow<T>
        val first = TvChannel("a", "Nature", "")
        val other = TvChannel("b", "Travel", "")
        val start = System.currentTimeMillis() + 600_000L
        val show = Program(start, start + 2_700_000L, "Oceans")
        val brief = Program(start, start + 60_000L, "News")
        val a = Reminder(first.name, show.title, start, show.stop)
        val b = Reminder(other.name, brief.title, start, brief.stop)
        val reopen = mutableIntStateOf(0)
        val marked = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, appText(R.string.epg_saved))
        try {
            val current = Program(start - 3_600_000L, start, "Live")
            flow<List<TvChannel>>("_channels").value = listOf(first, other)
            flow<Epg>("_epg").value = Epg(mapOf(
                "nature" to listOf(current, show, show.copy(start = show.stop, stop = show.stop + 2_700_000L)),
                "travel" to listOf(current, brief),
            ))
            compose.waitUntil(5000) { repo.channels.value.size == 2 && repo.epg.value.channels.isNotEmpty() }
            compose.setContent { key(reopen.intValue) { GuideScreen(repo, {}, {}) } }
            compose.onAllNodes(marked).assertCountEquals(0)
            compose.runOnIdle { Reminders.change(context, a, true) }
            compose.onNode(marked and hasText("Oceans")).assertIsDisplayed()
            compose.runOnIdle {
                check(Reminders.find(first, show.copy(stop = show.stop + 1000)) == a)
                check(Reminders.find(other, show) == null)
                check(Reminders.find(first, brief) == null)
                Reminders.change(context, b, true)
                Reminders.refresh(context)
                reopen.intValue++
            }
            compose.onAllNodes(marked).assertCountEquals(2)
            compose.onNode(marked and hasContentDescription("News")).assertIsDisplayed()
            val tile = compose.onNode(marked and hasText("Oceans"))
            tile.performClick()
            compose.onNodeWithText(appText(R.string.epg_reminder)).assertIsDisplayed()
            tile.performClick()
            compose.onNodeWithText(appText(R.string.epg_cancel)).performClick()
            compose.onAllNodes(marked).assertCountEquals(1)
            compose.onNode(marked and hasContentDescription("News")).assertIsDisplayed()
            compose.runOnIdle { Reminders.change(context, b, false) }
            compose.onAllNodes(marked).assertCountEquals(0)
        } finally {
            InstrumentationRegistry.getInstrumentation().runOnMainSync {
                Reminders.change(context, a, false)
                Reminders.change(context, b, false)
            }
            scope.cancel()
        }
    }
}
