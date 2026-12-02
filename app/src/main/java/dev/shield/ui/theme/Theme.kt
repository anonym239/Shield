@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package dev.shield.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.shield.core.checks.StatusLevel
import dev.shield.data.UiStyle

@Immutable
data class StatusColors(val green: Color, val yellow: Color, val red: Color, val onStatus: Color) {
    fun of(level: StatusLevel): Color = when (level) {
        StatusLevel.PROTECTED -> green
        StatusLevel.LIMITED -> yellow
        StatusLevel.UNPROTECTED -> red
    }
}

private val LightStatus = StatusColors(Color(0xFF1E8E5A), Color(0xFFC98A00), Color(0xFFC62828), Color.White)
private val DarkStatus = StatusColors(Color(0xFF5BD59A), Color(0xFFFFC94D), Color(0xFFFF7A70), Color(0xFF101412))

val LocalStatusColors = staticCompositionLocalOf { LightStatus }

private val Light: ColorScheme = lightColorScheme(
    primary = Color(0xFF1B6B4A),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFA6F2C8),
    onPrimaryContainer = Color(0xFF002113),
    secondary = Color(0xFF4E6356),
    surface = Color(0xFFF8FAF8),
    background = Color(0xFFF8FAF8),
    surfaceContainer = Color(0xFFECEFEC),
    surfaceContainerHigh = Color(0xFFE6E9E6),
)

private val Dark: ColorScheme = darkColorScheme(
    primary = Color(0xFF8AD6AD),
    onPrimary = Color(0xFF003822),
    primaryContainer = Color(0xFF005234),
    onPrimaryContainer = Color(0xFFA6F2C8),
    secondary = Color(0xFFB5CCBC),
    surface = Color(0xFF101412),
    background = Color(0xFF101412),
    surfaceContainer = Color(0xFF1C201E),
    surfaceContainerHigh = Color(0xFF262B28),
)

private val ShieldTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.SemiBold),
        displayMedium = t.displayMedium.copy(fontWeight = FontWeight.SemiBold),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.SemiBold),
    )
}

/** Big numbers on the dashboard. */
val BigNumber = TextStyle(fontSize = 34.sp, fontWeight = FontWeight.SemiBold, lineHeight = 38.sp)

// ---- "Clean" design: calm, near-monochrome surfaces, one indigo accent, soft large radii ----

private val CleanLightStatus = StatusColors(Color(0xFF15803D), Color(0xFFB45309), Color(0xFFDC2626), Color.White)
private val CleanDarkStatus = StatusColors(Color(0xFF4ADE80), Color(0xFFFBBF24), Color(0xFFF87171), Color(0xFF0B0B0F))

private val CleanLight: ColorScheme = lightColorScheme(
    primary = Color(0xFF4F46E5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE0E7FF),
    onPrimaryContainer = Color(0xFF1E1B4B),
    secondary = Color(0xFF52525B),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF4F4F5),
    onSecondaryContainer = Color(0xFF18181B),
    background = Color(0xFFF7F7F8),
    onBackground = Color(0xFF18181B),
    surface = Color(0xFFF7F7F8),
    onSurface = Color(0xFF18181B),
    onSurfaceVariant = Color(0xFF5B5B66),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF0F0F3),
    surfaceContainerHighest = Color(0xFFE8E8EC),
    outline = Color(0xFFA1A1AA),
    outlineVariant = Color(0xFFE4E4E7),
)

private val CleanDark: ColorScheme = darkColorScheme(
    primary = Color(0xFFA5B4FC),
    onPrimary = Color(0xFF1E1B4B),
    primaryContainer = Color(0xFF312E81),
    onPrimaryContainer = Color(0xFFE0E7FF),
    secondary = Color(0xFFD4D4D8),
    onSecondary = Color(0xFF18181B),
    secondaryContainer = Color(0xFF27272A),
    onSecondaryContainer = Color(0xFFF4F4F5),
    background = Color(0xFF0B0B0F),
    onBackground = Color(0xFFF4F4F5),
    surface = Color(0xFF0B0B0F),
    onSurface = Color(0xFFF4F4F5),
    onSurfaceVariant = Color(0xFFA1A1AA),
    surfaceContainerLowest = Color(0xFF0B0B0F),
    surfaceContainerLow = Color(0xFF121217),
    surfaceContainer = Color(0xFF16161C),
    surfaceContainerHigh = Color(0xFF1F1F27),
    surfaceContainerHighest = Color(0xFF2A2A33),
    outline = Color(0xFF71717A),
    outlineVariant = Color(0xFF27272A),
)

private val CleanShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(28.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

private val CleanTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.Light, letterSpacing = (-1).sp),
        displayMedium = t.displayMedium.copy(fontWeight = FontWeight.Light, letterSpacing = (-0.5).sp),
        displaySmall = t.displaySmall.copy(fontWeight = FontWeight.Normal, letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Medium, letterSpacing = (-0.25).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Medium),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Medium),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.Medium),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.2.sp),
    )
}

/** The chosen design, for screens that lay themselves out differently in [UiStyle.CLEAN]. */
val LocalUiStyle = staticCompositionLocalOf { UiStyle.CLASSIC }

@Composable
fun ShieldTheme(dynamicColor: Boolean = false, style: UiStyle = UiStyle.CLASSIC, content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val ctx = LocalContext.current
    val clean = style == UiStyle.CLEAN
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> if (dark) dynamicDarkColorScheme(ctx) else dynamicLightColorScheme(ctx)
        clean -> if (dark) CleanDark else CleanLight
        dark -> Dark
        else -> Light
    }
    val status = when {
        clean -> if (dark) CleanDarkStatus else CleanLightStatus
        else -> if (dark) DarkStatus else LightStatus
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalStatusColors provides status, LocalUiStyle provides style) {
        MaterialTheme(
            colorScheme = scheme,
            typography = if (clean) CleanTypography else ShieldTypography,
            shapes = if (clean) CleanShapes else MaterialTheme.shapes,
            content = content,
        )
    }
}
