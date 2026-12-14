package com.example.ui.theme

import android.app.Activity
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Immutable
data class MayaThemeTokens(
    val palette: MayaPalette = MayaPalettes.Default,
    val surfaceStyle: MayaSurfaceStyle = MayaSurfaceStyle.CLAY,
    val cornerStyle: MayaCornerStyle = MayaCornerStyle.ROUNDED,
    val fontStyle: MayaFontStyle = MayaFontStyle.NUNITO,
    val textScale: MayaTextScale = MayaTextScale.NORMAL,
)

val LocalMayaTheme = staticCompositionLocalOf { MayaThemeTokens() }

@Composable
fun MayaTheme(
    tokens: MayaThemeTokens = MayaThemeTokens(),
    content: @Composable () -> Unit,
) {
    val p = tokens.palette
    val colorScheme = remember(p) {
        if (p.isLight) {
            lightColorScheme(
                primary = p.primary,
                onPrimary = Color.White,
                primaryContainer = p.primary.copy(alpha = 0.14f),
                onPrimaryContainer = p.secondary,
                secondary = p.secondary,
                onSecondary = Color.White,
                background = p.background,
                onBackground = p.textPrimary,
                surface = p.surface,
                onSurface = p.textPrimary,
                surfaceVariant = p.elevated,
                onSurfaceVariant = p.textSecondary,
                outline = p.border,
                error = p.error,
                onError = Color.White,
            )
        } else {
            darkColorScheme(
                primary = p.primary,
                onPrimary = Color.White,
                primaryContainer = p.primary.copy(alpha = 0.22f),
                onPrimaryContainer = p.secondary,
                secondary = p.secondary,
                onSecondary = Color.White,
                background = p.background,
                onBackground = p.textPrimary,
                surface = p.surface,
                onSurface = p.textPrimary,
                surfaceVariant = p.elevated,
                onSurfaceVariant = p.textSecondary,
                outline = p.border,
                error = p.error,
                onError = Color.White,
            )
        }
    }

    val shapes = remember(tokens.cornerStyle) {
        val r = tokens.cornerStyle.baseRadiusDp
        Shapes(
            extraSmall = RoundedCornerShape((r * 0.4f).dp),
            small = RoundedCornerShape((r * 0.65f).dp),
            medium = RoundedCornerShape(r.dp),
            large = RoundedCornerShape((r * 1.25f).dp),
            extraLarge = RoundedCornerShape((r * 1.5f).dp),
        )
    }

    val typography = remember(tokens.fontStyle, tokens.textScale) {
        buildMayaTypography(tokens.fontStyle, tokens.textScale)
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        LaunchedEffect(view, p.isLight) {
            val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
            val insetsController = WindowCompat.getInsetsController(window, view)
            insetsController.isAppearanceLightStatusBars = p.isLight
            insetsController.isAppearanceLightNavigationBars = p.isLight
        }
    }

    CompositionLocalProvider(LocalMayaTheme provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
