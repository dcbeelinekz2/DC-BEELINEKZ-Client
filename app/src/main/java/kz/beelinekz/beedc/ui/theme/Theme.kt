package kz.beelinekz.beedc.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

@Immutable
data class BeeExtraColors(
    val online: Color,
    val operator: Color,
    val passive: Color,
    val stripeDark: Color,
    val stripeGold: Color,
    val monoSubtle: Color,
)

val LocalBeeColors = staticCompositionLocalOf {
    BeeExtraColors(
        online = StatusOnline,
        operator = StatusOperator,
        passive = StatusPassive,
        stripeDark = BeeInk,
        stripeGold = BeeGold,
        monoSubtle = ObsidianTextSecondary,
    )
}

private val BeeDarkColorScheme = darkColorScheme(
    primary = BeeGold,
    onPrimary = BeeInk,
    primaryContainer = BeeGoldDim,
    onPrimaryContainer = BeeGoldBright,
    secondary = StatusOperator,
    onSecondary = BeeInk,
    secondaryContainer = Color(0xFF332615),
    onSecondaryContainer = Color(0xFFFFD394),
    tertiary = StatusPassive,
    onTertiary = BeeInk,
    tertiaryContainer = Color(0xFF132A40),
    onTertiaryContainer = Color(0xFFAED7FF),
    background = ObsidianBg,
    onBackground = ObsidianTextPrimary,
    surface = ObsidianSurface,
    onSurface = ObsidianTextPrimary,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = ObsidianTextSecondary,
    surfaceContainerLowest = Color(0xFF0A0B0D),
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHigh,
    surfaceContainerHighest = Color(0xFF2D323E),
    outline = ObsidianBorder,
    outlineVariant = Color(0xFF232731),
    error = StatusError,
    onError = Color.White,
    errorContainer = StatusErrorBg,
    onErrorContainer = Color(0xFFFFB4B7),
)

private val BeeLightColorScheme = lightColorScheme(
    primary = BeeInk,
    onPrimary = BeeGold,
    primaryContainer = BeeGold,
    onPrimaryContainer = BeeInk,
    secondary = BeeGoldDeep,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFF0B8),
    onSecondaryContainer = BeeInk,
    tertiary = Color(0xFF0F66BD),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFD6EAFF),
    onTertiaryContainer = Color(0xFF092A4C),
    background = LightBg,
    onBackground = LightTextPrimary,
    surface = LightSurface,
    onSurface = LightTextPrimary,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightTextSecondary,
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF9F8F4),
    surfaceContainer = LightSurfaceElevated,
    surfaceContainerHigh = LightSurfaceHigh,
    surfaceContainerHighest = Color(0xFFDAD6CA),
    outline = LightBorder,
    outlineVariant = Color(0xFFE5E2D8),
    error = Color(0xFFC72C33),
    onError = Color.White,
    errorContainer = Color(0xFFFFE0E1),
    onErrorContainer = Color(0xFF630D11),
)

val BeeShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(24.dp),
)

enum class ThemeMode(val label: String) {
    DARK("Тёмная Bee"),
    LIGHT("Светлая Bee"),
    SYSTEM("Системная")
}

@Composable
fun BeeDcTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    content: @Composable () -> Unit
) {
    val isDark = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
    val colorScheme = if (isDark) BeeDarkColorScheme else BeeLightColorScheme
    val extraColors = if (isDark) {
        BeeExtraColors(
            online = StatusOnline,
            operator = StatusOperator,
            passive = StatusPassive,
            stripeDark = BeeInk,
            stripeGold = BeeGold,
            monoSubtle = ObsidianTextSecondary,
        )
    } else {
        BeeExtraColors(
            online = StatusOnlineDark,
            operator = Color(0xFFB96800),
            passive = Color(0xFF0F66BD),
            stripeDark = BeeInk,
            stripeGold = BeeGold,
            monoSubtle = LightTextSecondary,
        )
    }

    CompositionLocalProvider(LocalBeeColors provides extraColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = AppTypography,
            shapes = BeeShapes,
            content = content
        )
    }
}
