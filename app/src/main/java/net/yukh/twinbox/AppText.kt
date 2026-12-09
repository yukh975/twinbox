package net.yukh.twinbox

import android.content.res.Resources
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes

// Application resources follow the Android configuration and are shared by screens and background tasks.
@Volatile
internal lateinit var appResources: Resources

internal fun appText(@StringRes id: Int, vararg args: Any?): String =
    if (args.isEmpty()) appResources.getString(id) else appResources.getString(id, *args)

internal fun appQuantity(@PluralsRes id: Int, count: Int): String =
    appResources.getQuantityString(id, count, count)
