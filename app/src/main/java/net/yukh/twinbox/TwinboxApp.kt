package net.yukh.twinbox

import android.app.Application
import android.content.Context
import net.yukh.twinbox.data.AppRepo

class TwinboxApp : Application() {
    lateinit var repo: AppRepo
        private set

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLanguage.localizedContext(base))
    }

    override fun onCreate() {
        super.onCreate()
        appResources = resources
        // jcifs-ng ищем под нашим класслоадером, без глобальных свойств
        System.setProperty("java.protocol.handler.pkgs", "jcifs")
        repo = AppRepo(this, appScope)
    }

    /** Фоновое обновление плейлистов/EPG (будильник раз в 6 часов, см. PlaylistLoader.scheduleReload). */
    val appScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + kotlinx.coroutines.Dispatchers.IO,
    )
}
