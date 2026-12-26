package net.yukh.twinbox

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import java.util.Locale

enum class AppLanguage(val tag: String, val labelRes: Int) {
    SYSTEM("system", R.string.system_language),
    RUSSIAN("ru", R.string.language_russian),
    ENGLISH("en", R.string.language_english),
    CHINESE("zh-Hans-CN", R.string.language_simplified_chinese);

    fun save(context: Context): Boolean {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, tag).commit()
    }

    companion object {
        private const val PREFS = "interface"
        private const val KEY = "language"

        fun current(context: Context): AppLanguage {
            val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            return entries.firstOrNull { it.tag == saved } ?: SYSTEM
        }

        internal fun fromSystemLocale(locale: Locale): AppLanguage = when (locale.language) {
            "ru" -> RUSSIAN
            "zh" -> when {
                locale.script == "Hans" -> CHINESE
                locale.script.isNotEmpty() || locale.country in setOf("TW", "HK", "MO") -> ENGLISH
                else -> CHINESE
            }
            else -> ENGLISH
        }

        fun localizedContext(context: Context): Context {
            val selection = current(context)
            val systemLocale = Resources.getSystem().configuration.locales[0]
            val language = if (selection == SYSTEM) fromSystemLocale(systemLocale) else selection
            val locales = LocaleList(Locale.forLanguageTag(language.tag))
            LocaleList.setDefault(locales)
            return context.createConfigurationContext(Configuration().apply { setLocales(locales) })
        }
    }
}
