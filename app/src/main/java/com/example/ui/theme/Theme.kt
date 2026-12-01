package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val ArachneDarkColorScheme = darkColorScheme(
    primary = TorchAmber,
    onPrimary = Color(0xFF281804),
    primaryContainer = TorchAmberContainer,
    onPrimaryContainer = TorchOnContainer,
    secondary = VerdigrisTeal,
    onSecondary = Color(0xFF042220),
    secondaryContainer = VerdigrisContainer,
    onSecondaryContainer = VerdigrisOnContainer,
    tertiary = ArcaneViolet,
    onTertiary = Color(0xFF1F1633),
    tertiaryContainer = ArcaneContainer,
    onTertiaryContainer = Color(0xFFE6DCFF),
    background = ObsidianBg,
    onBackground = ParchmentText,
    surface = BasaltSurface,
    onSurface = ParchmentText,
    surfaceVariant = BasaltSurfaceVariant,
    onSurfaceVariant = SlateTextSecondary,
    surfaceContainerLow = BasaltSurface,
    surfaceContainer = BasaltSurfaceVariant,
    surfaceContainerHigh = BasaltElevated,
    outline = BasaltBorder,
    outlineVariant = Color(0xFF282D39),
    error = GarnetRed,
    onError = Color(0xFF330A0C),
    errorContainer = GarnetContainer,
    onErrorContainer = Color(0xFFFFDAD9)
)

private val ArachneLightColorScheme = lightColorScheme(
    primary = EmberPrimaryLight,
    onPrimary = Color.White,
    primaryContainer = EmberContainerLight,
    onPrimaryContainer = Color(0xFF341A00),
    secondary = VerdigrisLight,
    onSecondary = Color.White,
    secondaryContainer = VerdigrisContainerLight,
    onSecondaryContainer = Color(0xFF00201D),
    background = ParchmentBg,
    onBackground = IronInk,
    surface = ParchmentSurface,
    onSurface = IronInk,
    surfaceVariant = ParchmentSurfaceVariant,
    onSurfaceVariant = IronInkSecondary,
    outline = Color(0xFFB7AA94),
    error = Color(0xFFB3261E),
    onError = Color.White
)

val ArachneShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(24.dp)
)

enum class ThemePreference {
    DARK,
    LIGHT,
    SYSTEM
}

@Composable
fun ArachneWinTheme(
    themePreference: ThemePreference = ThemePreference.DARK,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit
) {
    val darkTheme = when (themePreference) {
        ThemePreference.DARK -> true
        ThemePreference.LIGHT -> false
        ThemePreference.SYSTEM -> isSystemInDarkTheme()
    }

    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> ArachneDarkColorScheme
        else -> ArachneLightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = ArachneShapes,
        content = content
    )
}
