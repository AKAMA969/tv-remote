package com.gatu.tvremote.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF42A5FF),
    onPrimary = Color(0xFF001B35),
    primaryContainer = Color(0xFF123C70),
    onPrimaryContainer = Color(0xFFD8EBFF),

    secondary = Color(0xFF8EC5FF),
    onSecondary = Color(0xFF08213B),
    secondaryContainer = Color(0xFF203D5B),
    onSecondaryContainer = Color(0xFFD8EAFF),

    tertiary = Color(0xFF00D9FF),
    onTertiary = Color(0xFF002A33),

    background = Color(0xFF050810),
    onBackground = Color(0xFFF2F6FF),

    surface = Color(0xFF0D1422),
    onSurface = Color(0xFFF2F6FF),

    surfaceVariant = Color(0xFF182438),
    onSurfaceVariant = Color(0xFFB9CBE3),

    outline = Color(0xFF42658D),
    outlineVariant = Color(0xFF263B56),

    error = Color(0xFFFF5252),
    onError = Color(0xFF300000),
)

@Composable
fun TvRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
