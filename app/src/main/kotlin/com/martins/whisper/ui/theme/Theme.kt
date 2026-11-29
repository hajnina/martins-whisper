package com.martins.whisper.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp

/** The one app theme: Material 3 Expressive (expressive motion scheme) with the indigo brand. */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MartinsWhisperTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) WhisperDarkColorScheme else WhisperLightColorScheme,
        motionScheme = MotionScheme.expressive(),
        shapes = WhisperShapes,
        typography = WhisperTypography,
        content = content,
    )
}

val WhisperShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(16.dp),
    medium = RoundedCornerShape(24.dp),
    large = RoundedCornerShape(32.dp),
    extraLarge = RoundedCornerShape(40.dp),
)

val WhisperPillShape = RoundedCornerShape(36.dp)
