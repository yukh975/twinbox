package net.yukh.twinbox

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.launch

/** Будильник из PlaylistLoader: ссылки провайдера протухают — обновляем каналы и гид. */
class RefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? TwinboxApp ?: return
        app.appScope.launch {
            runCatching { app.repo.sync(force = false) }
        }
    }
}
