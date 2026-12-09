package net.yukh.twinbox

import android.content.res.Configuration
import android.os.LocaleList
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import java.util.Locale

@RunWith(AndroidJUnit4::class)
class AppLanguageTest {
    @Test
    fun systemLocaleSelection() {
        val expected = mapOf(
            "ru-RU" to AppLanguage.RUSSIAN,
            "en-GB" to AppLanguage.ENGLISH,
            "zh-CN" to AppLanguage.CHINESE,
            "zh-Hans-SG" to AppLanguage.CHINESE,
            "zh-Hant-TW" to AppLanguage.ENGLISH,
            "es-ES" to AppLanguage.ENGLISH,
        )
        expected.forEach { (tag, language) ->
            assertEquals(tag, language, AppLanguage.fromSystemLocale(Locale.forLanguageTag(tag)))
        }
    }

    @Test
    fun appResourcesAreAvailableInAllThreeLanguages() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val expected = mapOf(
            AppLanguage.RUSSIAN to ("Настройки" to "Выбрано"),
            AppLanguage.ENGLISH to ("Settings" to "Selected"),
            AppLanguage.CHINESE to ("设置" to "已选中"),
        )
        expected.forEach { (language, labels) ->
            val config = Configuration().apply {
                setLocales(LocaleList(Locale.forLanguageTag(language.tag)))
            }
            val resources = context.createConfigurationContext(config).resources
            assertEquals(labels.first, resources.getString(R.string.settings))
            assertEquals(labels.second, resources.getString(R.string.selected_option))
        }
    }
}
