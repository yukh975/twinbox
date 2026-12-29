package net.yukh.twinbox.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

val Bg = Color(0xFF0E1116)
val Panel = Color(0xFF161B22)
val PanelHi = Color(0xFF1F2630)
val Accent = Color(0xFFE8B04B)
val TextMain = Color(0xFFF2F4F7)
val TextDim = Color(0xFF8A93A2)
val Live = Color(0xFFE4572E)

private val scheme = darkColorScheme(
    primary = Accent,
    onPrimary = Color(0xFF20170A),
    secondary = Accent,
    background = Bg,
    onBackground = TextMain,
    surface = Panel,
    onSurface = TextMain,
    surfaceVariant = PanelHi,
    onSurfaceVariant = TextDim,
    error = Live,
)

/** Крупная типографика под диван: читается с 3 метров. */
private val type = Typography(
    headlineMedium = Typography().headlineMedium.copy(fontSize = 30.sp, fontWeight = FontWeight.SemiBold),
    titleLarge = Typography().titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.Medium),
    titleMedium = Typography().titleMedium.copy(fontSize = 18.sp),
    bodyLarge = Typography().bodyLarge.copy(fontSize = 18.sp),
    bodyMedium = Typography().bodyMedium.copy(fontSize = 16.sp),
    labelLarge = Typography().labelLarge.copy(fontSize = 16.sp),
)

@Composable
fun TwinboxTheme(scale: Int = 100, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = type) {
        val density = androidx.compose.ui.platform.LocalDensity.current
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides
            androidx.compose.ui.unit.Density(density.density, density.fontScale * scale.coerceIn(85, 130) / 100f)) {
            net.yukh.twinbox.ui.common.TvFocusTheme { content() }
        }
    }
}
