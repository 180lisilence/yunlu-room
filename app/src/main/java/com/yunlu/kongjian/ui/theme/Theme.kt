package com.yunlu.kongjian.ui.theme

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

private val LightColors = lightColorScheme(
    primary = Color(0xFF0A8F79),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFD2F5EC),
    onPrimaryContainer = Color(0xFF00201A),
    secondary = Color(0xFF3F6BD8),
    background = Color(0xFFF2F5FA),
    onBackground = Color(0xFF0D1220),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF0D1220),
    surfaceVariant = Color(0xFFE8EEF6),
    onSurfaceVariant = Color(0xFF54607A),
    outlineVariant = Color(0xFFD8E0EC),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF00F5C4),
    onPrimary = Color(0xFF00201A),
    primaryContainer = Color(0xFF003A31),
    onPrimaryContainer = Color(0xFFB9FFEC),
    secondary = Color(0xFF4F8BFF),
    background = Color(0xFF060A14),
    onBackground = Color(0xFFD7E3F5),
    surface = Color(0xFF0B1322),
    onSurface = Color(0xFFD7E3F5),
    surfaceVariant = Color(0xFF0E1728),
    onSurfaceVariant = Color(0xFF6E8099),
    outline = Color(0xFF16324A),
    outlineVariant = Color(0xFF16324A),
)

@Composable
fun AppManagerTheme(
    darkTheme: Boolean = com.yunlu.kongjian.core.util.UiPrefs.let {
        when (it.themeMode) {
            1 -> false
            2 -> true
            else -> isSystemInDarkTheme()
        }
    },
    // Dynamic color reads wallpaper colors synchronously on the main thread; on
    // some ROMs this call blocks long enough that the system splash screen
    // never goes away (app appears stuck at the launcher icon). Default OFF.
    dynamicColor: Boolean = com.yunlu.kongjian.core.util.UiPrefs.dynamicColor,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }

        darkTheme -> DarkColors
        else -> LightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        content = content,
    )
}
