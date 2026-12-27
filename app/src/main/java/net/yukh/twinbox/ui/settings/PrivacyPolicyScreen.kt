package net.yukh.twinbox.ui.settings

import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import net.yukh.twinbox.R
import net.yukh.twinbox.ui.common.AutoFocus
import net.yukh.twinbox.ui.common.ScreenScaffold
import net.yukh.twinbox.ui.common.screenContentPad
import net.yukh.twinbox.ui.common.wakeFocus
import net.yukh.twinbox.ui.theme.Accent
import net.yukh.twinbox.ui.theme.TextMain

@Composable
internal fun PrivacyPolicyScreen() {
    ReadingScreen(stringResource(R.string.privacy_policy)) {
        PolicyText(R.string.privacy_intro)
        PolicySection(R.string.privacy_site_title, R.string.privacy_site)
        PolicySection(R.string.privacy_media_title, R.string.privacy_media)
        PolicySection(R.string.privacy_photos_title, R.string.privacy_photos)
        PolicySection(R.string.privacy_backup_title, R.string.privacy_backup)
        PolicySection(R.string.privacy_donations_title, R.string.privacy_donations)
        PolicySection(R.string.privacy_contact_title, R.string.privacy_contact)
    }
}

@Composable
internal fun ReadingScreen(title: String, content: @Composable () -> Unit) {
    val scroll = rememberScrollState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    ScreenScaffold(title, showBack = true) {
        AutoFocus(focus)
        Column(
            Modifier.fillMaxSize().padding(horizontal = screenContentPad())
                .focusRequester(focus).wakeFocus()
                .onPreviewKeyEvent { event ->
                    if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    // Keep the last lines in view when advancing a page with the remote.
                    val fraction = when (event.key) {
                        Key.DirectionDown -> 0.25f
                        Key.DirectionUp -> if (scroll.canScrollBackward) -0.25f else return@onPreviewKeyEvent false
                        Key.PageDown -> 0.85f
                        Key.PageUp -> -0.85f
                        else -> return@onPreviewKeyEvent false
                    }
                    scope.launch { scroll.scrollBy(scroll.viewportSize * fraction) }
                    true
                }
                .focusable().verticalScroll(scroll).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
            content()
        }
    }
}

@Composable
private fun PolicySection(title: Int, body: Int) {
    Text(
        stringResource(title),
        Modifier.padding(top = 20.dp, bottom = 6.dp).semantics { heading() },
        color = Accent, fontSize = 19.sp, lineHeight = 25.sp,
    )
    PolicyText(body)
}

@Composable
private fun PolicyText(body: Int) {
    Text(stringResource(body), color = TextMain, fontSize = 16.sp, lineHeight = 24.sp)
}
