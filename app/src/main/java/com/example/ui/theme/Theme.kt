package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext

private val DarkColorScheme = darkColorScheme(
    primary = Color(0xFFBFDBFE),
    onPrimary = Color(0xFF061529),
    primaryContainer = Color(0xFF163A63),
    onPrimaryContainer = Color(0xFFEFF6FF),
    secondary = SafetyAmberLight,
    onSecondary = Color(0xFF2B1300),
    secondaryContainer = Color(0xFF452408),
    onSecondaryContainer = Color(0xFFFEF3C7),
    tertiary = Color(0xFF5EEAD4),
    onTertiary = Color(0xFF042F2E),
    background = DarkBackground,
    surface = DarkSurface,
    surfaceVariant = DarkCard,
    onBackground = DarkText,
    onSurface = DarkText,
    onSurfaceVariant = DarkTextMuted,
    outline = Color(0xFF64748B),
    outlineVariant = TableBorderDark
)

private val LightColorScheme = lightColorScheme(
    primary = NavyPrimary,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFE2EBF6),
    onPrimaryContainer = NavyDark,
    secondary = SafetyAmber,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFFAF0E1),
    onSecondaryContainer = SafetyAmberDark,
    tertiary = BlueprintTeal,
    onTertiary = Color.White,
    background = SurfaceLight,
    surface = CardLight,
    surfaceVariant = Color(0xFFE8EDF3),
    onBackground = TextDark,
    onSurface = TextDark,
    onSurfaceVariant = TextMuted,
    outline = Color(0xFF475569),
    outlineVariant = TableBorderLight
)

@Composable
fun MyApplicationTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = false, // Always use formal executive engineering theme
    content: @Composable () -> Unit
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkColorScheme
        else -> LightColorScheme
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        content = content
    )
}
