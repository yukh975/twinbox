package net.yukh.twinbox.iptv

import android.app.*
import android.content.*
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import net.yukh.twinbox.MainActivity
import net.yukh.twinbox.R
import net.yukh.twinbox.appText
import net.yukh.twinbox.ui.common.PillButton
import net.yukh.twinbox.ui.photos.PhotoDialog
import net.yukh.twinbox.ui.settings.SettingsRow
import org.json.JSONObject
import java.util.UUID

internal data class Reminder(
    val channel: String, val title: String, val start: Long, val end: Long,
    val target: String = "",
) {
    constructor(ch: TvChannel, row: Program) : this(ch.name, row.title, row.start, row.stop, ch.visibilityKey)

    // Preserve existing reminders from 149, which only stored the channel name.
    val key get(): String {
        val identity = "$start\n$channel\n$title" + if (target.isEmpty()) "" else "\n$target"
        return UUID.nameUUIDFromBytes(identity.toByteArray()).toString()
    }
    fun active(now: Long) = now in start until end
    fun matches(ch: TvChannel) = channel == ch.name && (target.isEmpty() || target == ch.visibilityKey)
    fun resolve(visible: List<TvChannel>) = visible.singleOrNull { matches(it) && !it.isAdult() }
}

/** Keep reminders until acknowledged or over. No stream URLs or exact-alarm permission. */
internal object Reminders {
    private const val CHANNEL = "epg"
    private const val OPEN = "net.yukh.twinbox.OPEN_REMINDER."
    private const val DISMISS = "net.yukh.twinbox.DISMISS_REMINDER."
    private fun prefs(c: Context) = c.getSharedPreferences("programme-reminders", Context.MODE_PRIVATE)
    private fun all(c: Context) = prefs(c).all.values.mapNotNull { raw ->
        runCatching {
            val j = JSONObject(raw as String)
            Reminder(j.getString("channel"), j.getString("title"), j.getLong("start"), j.getLong("end"),
                j.optString("target", "")) to j.optString("ticket", "")
        }.getOrNull()
    }
    private fun store(c: Context, r: Reminder, ticket: String = "") {
        prefs(c).edit().putString(r.key, JSONObject().put("channel", r.channel).put("title", r.title)
            .put("start", r.start).put("end", r.end).put("target", r.target)
            .put("ticket", ticket).toString()).apply()
    }
    private val next = MutableStateFlow<Long?>(null)
    private var byStart by mutableStateOf<Map<Long, List<Reminder>>>(emptyMap())
    var due by mutableStateOf<List<Reminder>>(emptyList())
        private set
    var requested by mutableStateOf<Reminder?>(null)
        private set
    fun clearRequest(item: Reminder) {
        if (requested == item) requested = null
    }
    fun find(ch: TvChannel, program: Program): Reminder? =
        byStart[program.start]?.firstOrNull { it.matches(ch) && it.title == program.title }

    fun contains(c: Context, r: Reminder) = prefs(c).contains(r.key)
    private fun remove(c: Context, r: Reminder) {
        prefs(c).edit().remove(r.key).apply()
        manager(c)?.cancel(r.key, 1)
        clearRequest(r)
    }
    fun change(c: Context, r: Reminder, enable: Boolean) {
        if (enable) store(c, r) else remove(c, r)
        refresh(c)
    }
    private fun manager(c: Context) = c.getSystemService(NotificationManager::class.java)
    fun allowed(c: Context): Boolean {
        val m = manager(c) ?: return false
        return m.areNotificationsEnabled() && m.getNotificationChannel(CHANNEL)?.importance != NotificationManager.IMPORTANCE_NONE
    }

    // The exported activity accepts only an opaque, locally issued notification ticket.
    // Never use a stream URL or a channel id supplied by an external intent.
    fun open(c: Context, intent: Intent?) {
        val action = intent?.action?.takeIf { it.startsWith(OPEN) } ?: return
        val token = action.removePrefix(OPEN).takeIf { it.isNotBlank() } ?: return
        val r = all(c).singleOrNull { it.second == token }?.first ?: return
        if (!r.active(System.currentTimeMillis())) return
        refresh(c, true)
        requested = r
    }

    fun receive(c: Context, intent: Intent) {
        val action = intent.action.orEmpty()
        if (action.startsWith(DISMISS)) {
            val token = action.removePrefix(DISMISS)
            if (token.isNotEmpty()) all(c).firstOrNull { it.second == token }?.let { remove(c, it.first) }
        }
        refresh(c)
    }

    internal fun openIntent(c: Context, ticket: String) =
        Intent(c, MainActivity::class.java).setAction(OPEN + ticket)

    private fun notify(c: Context, r: Reminder, now: Long) {
        val m = manager(c) ?: return
        val ticket = UUID.randomUUID().toString()
        m.createNotificationChannel(NotificationChannel(CHANNEL, appText(R.string.epg_remind), NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(c, 0, openIntent(c, ticket),
            PendingIntent.FLAG_IMMUTABLE)
        val dismiss = PendingIntent.getBroadcast(c, 0, Intent(c, ReminderReceiver::class.java).setAction(DISMISS + ticket),
            PendingIntent.FLAG_IMMUTABLE)
        val note = Notification.Builder(c, CHANNEL).setContentTitle(r.channel).setContentText(r.title)
            .setSmallIcon(R.drawable.ic_reminder).setContentIntent(open).setDeleteIntent(dismiss)
            .setAutoCancel(true).setOnlyAlertOnce(true).setCategory(Notification.CATEGORY_REMINDER)
            .setTimeoutAfter(r.end - now).build()
        m.notify(r.key, 1, note)
        store(c, r, ticket)
    }

    // All mutations happen on the main thread, including alarm callbacks.
    fun refresh(c: Context, visible: Boolean = foreground) {
        val pending = all(c)
        if (pending.isEmpty() && next.value == null && byStart.isEmpty()) return
        val now = System.currentTimeMillis()
        val valid = ArrayList<Reminder>()
        for ((r, ticket) in pending) {
            if (r.end <= now) { remove(c, r); continue }
            valid.add(r)
            if (!visible && r.active(now) && ticket.isEmpty() && allowed(c)) runCatching { notify(c, r, now) }
        }
        byStart = valid.groupBy { it.start }
        due = valid.filter { it.active(now) }.sortedBy { it.start }
        val soon = valid.filter { it.start > now }.minOfOrNull { it.start }
        next.value = listOfNotNull(soon, due.minOfOrNull { it.end }).minOrNull()
        val alarms = c.getSystemService(AlarmManager::class.java) ?: return
        val intent = PendingIntent.getBroadcast(c, 0, Intent(c, ReminderReceiver::class.java), PendingIntent.FLAG_IMMUTABLE)
        if (soon != null && allowed(c)) alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, soon, intent)
        else alarms.cancel(intent)
    }

    private var foreground = false
    suspend fun observe(c: Context) {
        foreground = true
        try {
            refresh(c)
            next.collectLatest { at ->
                if (at == null) return@collectLatest
                // A monotonic delay can end before the wall-clock boundary. The same
                // timestamp will not be emitted again by StateFlow, so wait out the rest.
                while (true) {
                    val remaining = at - System.currentTimeMillis()
                    if (remaining <= 0L) break
                    delay(remaining)
                }
                refresh(c)
            }
        } finally {
            foreground = false
            if (due.isNotEmpty()) refresh(c)
        }
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Reminders.receive(context, intent)
}

@Composable
internal fun ReminderDialog(reminder: Reminder, close: () -> Unit, watch: () -> Unit) {
    val c = LocalContext.current
    val exists = Reminders.contains(c, reminder)
    fun save() {
        if (reminder.start > System.currentTimeMillis()) {
            Reminders.change(c, reminder, true)
            Toast.makeText(c, appText(if (Reminders.allowed(c)) R.string.epg_saved else R.string.epg_visible), Toast.LENGTH_LONG).show()
        }
        close()
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { save() }
    PhotoDialog("${reminder.channel} · ${reminder.title}", close) { focus ->
        SettingsRow(appText(if (exists) R.string.epg_cancel else R.string.epg_remind),
            subtitle = appText(R.string.epg_timing), focusRequester = focus) {
            if (exists) { Reminders.change(c, reminder, false); close() }
            else if (Build.VERSION.SDK_INT >= 33 && !Reminders.allowed(c))
                permission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            else save()
        }
        SettingsRow(appText(R.string.watch_150)) { close(); watch() }
    }
}
