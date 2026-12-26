package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import net.yukh.twinbox.AppLanguage
import net.yukh.twinbox.R
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.screenContentPad

@Composable
fun LanguageScreen(language: AppLanguage, onSelect: (AppLanguage) -> Unit) {
    val selectedFocus = remember { FocusRequester() }
    AutoFocus(selectedFocus, language)
    ScreenScaffold(stringResource(R.string.app_language), showBack = true) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).padding(horizontal = screenContentPad()),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            AppLanguage.entries.forEach { option ->
                SettingsRow(
                    title = stringResource(option.labelRes),
                    trailing = if (option == language) stringResource(R.string.selected_option) else "",
                    focusRequester = if (option == language) selectedFocus else null,
                ) { onSelect(option) }
            }
            val context = androidx.compose.ui.platform.LocalContext.current
            ResetControl(stringResource(R.string.app_language), language != AppLanguage.SYSTEM) {
                if (AppLanguage.SYSTEM.save(context)) {
                    (context as? android.app.Activity)?.recreate()
                    true
                } else false
            }
        }
    }
}
