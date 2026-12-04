package com.padmakar.phonesehield.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowInsetsControllerCompat
import com.padmakar.phonesehield.domain.model.ThemeMode

@Immutable
data class SecurityColors(
    val statusGreen: Color,
    val statusGreenContainer: Color,
    val onStatusGreenContainer: Color,
    val alertRed: Color,
    val alertRedContainer: Color,
    val onAlertRedContainer: Color,
    val standbyAmber: Color,
    val standbyAmberContainer: Color,
    val onStandbyAmberContainer: Color,
    val heroNavyStart: Color,
    val heroNavyEnd: Color,
    val cardBorder: Color,
    val screenTimePalette: List<Color>,
)

private val DarkSecurityColors = SecurityColors(
    statusGreen = EmeraldShieldDark,
    statusGreenContainer = EmeraldContainerDark,
    onStatusGreenContainer = EmeraldShieldDark,
    alertRed = CrimsonAlertDark,
    alertRedContainer = CrimsonContainerDark,
    onAlertRedContainer = CrimsonAlertDark,
    standbyAmber = AmberStandbyDark,
    standbyAmberContainer = AmberContainerDark,
    onStandbyAmberContainer = AmberStandbyDark,
    heroNavyStart = NavyDeep,
    heroNavyEnd = NavyCardElevated,
    cardBorder = NavyBorderDark,
    screenTimePalette = listOf(
        ChartBlueDark,
        ChartCoralDark,
        ChartAmberDark,
        ChartEmeraldDark,
        ChartVioletDark,
        ChartCyanDark,
        ChartOrangeOtherDark,
    ),
)

private val LightSecurityColors = SecurityColors(
    statusGreen = EmeraldShieldLight,
    statusGreenContainer = EmeraldContainerLight,
    onStatusGreenContainer = EmeraldShieldLight,
    alertRed = CrimsonAlertLight,
    alertRedContainer = CrimsonContainerLight,
    onAlertRedContainer = CrimsonAlertLight,
    standbyAmber = AmberStandbyLight,
    standbyAmberContainer = AmberContainerLight,
    onStandbyAmberContainer = AmberStandbyLight,
    heroNavyStart = NavyDeep,
    heroNavyEnd = NavyCardElevated,
    cardBorder = IceBorderLight,
    screenTimePalette = listOf(
        ChartBlueLight,
        ChartCoralLight,
        ChartAmberLight,
        ChartEmeraldLight,
        ChartVioletLight,
        ChartCyanLight,
        ChartOrangeOtherLight,
    ),
)

val LocalSecurityColors = staticCompositionLocalOf { DarkSecurityColors }

private val DarkColorScheme = darkColorScheme(
    primary = CyanElectric,
    onPrimary = NavyAbyss,
    primaryContainer = CyanContainerDark,
    onPrimaryContainer = CyanElectric,
    secondary = EmeraldShieldDark,
    onSecondary = NavyAbyss,
    secondaryContainer = EmeraldContainerDark,
    onSecondaryContainer = EmeraldShieldDark,
    tertiary = AmberStandbyDark,
    onTertiary = NavyAbyss,
    error = CrimsonAlertDark,
    onError = NavyAbyss,
    errorContainer = CrimsonContainerDark,
    onErrorContainer = CrimsonAlertDark,
    background = NavyAbyss,
    onBackground = TextIcePrimary,
    surface = NavyDeep,
    onSurface = TextIcePrimary,
    surfaceVariant = NavyCard,
    onSurfaceVariant = TextSlateSecondary,
    surfaceContainerLowest = NavyAbyss,
    surfaceContainerLow = NavySurfaceLow,
    surfaceContainer = NavyCard,
    surfaceContainerHigh = NavyCardElevated,
    outline = NavyBorderDark,
    outlineVariant = NavyBorderDark,
)

private val LightColorScheme = lightColorScheme(
    primary = NavyBlueAction,
    onPrimary = Color.White,
    primaryContainer = BlueContainerLight,
    onPrimaryContainer = NavyBlueAction,
    secondary = EmeraldShieldLight,
    onSecondary = Color.White,
    secondaryContainer = EmeraldContainerLight,
    onSecondaryContainer = EmeraldShieldLight,
    tertiary = AmberStandbyLight,
    onTertiary = Color.White,
    error = CrimsonAlertLight,
    onError = Color.White,
    errorContainer = CrimsonContainerLight,
    onErrorContainer = CrimsonAlertLight,
    background = IceCanvas,
    onBackground = NavyInk,
    surface = IceSurface,
    onSurface = NavyInk,
    surfaceVariant = IceSurfaceLow,
    onSurfaceVariant = SlateInkSecondary,
    surfaceContainerLowest = IceSurface,
    surfaceContainerLow = IceSurfaceLow,
    surfaceContainer = IceSurface,
    surfaceContainerHigh = IceCardElevated,
    outline = IceBorderLight,
    outlineVariant = IceBorderLight,
)

@Composable
fun PhoneShieldTheme(
    themeMode: ThemeMode = ThemeMode.DARK,
    highContrastAlerts: Boolean = true,
    content: @Composable () -> Unit,
) {
    val useDarkTheme = when (themeMode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = if (useDarkTheme) DarkColorScheme else LightColorScheme
    val baseSecurityColors = if (useDarkTheme) DarkSecurityColors else LightSecurityColors
    val securityColors = if (useDarkTheme && highContrastAlerts) {
        baseSecurityColors.copy(alertRed = CrimsonAlertHighContrastDark)
    } else {
        baseSecurityColors
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            val controller = WindowInsetsControllerCompat(window, view)
            controller.isAppearanceLightStatusBars = !useDarkTheme
            controller.isAppearanceLightNavigationBars = !useDarkTheme
        }
    }

    CompositionLocalProvider(LocalSecurityColors provides securityColors) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = PhoneShieldTypography,
            shapes = PhoneShieldShapes,
            content = content,
        )
    }
}
