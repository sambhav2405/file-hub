package com.sambhavjain.filehub

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val Light = lightColorScheme(
    primary = Color(0xFFD6336C), onPrimary = Color.White, primaryContainer = Color(0xFFFFD6E4), onPrimaryContainer = Color(0xFF7A1238),
    secondaryContainer = Color(0xFFFFD6E4), onSecondaryContainer = Color(0xFF7A1238),
    background = Color.Transparent, surface = Color.Transparent, onSurface = Color(0xFF5A2840), onBackground = Color(0xFF5A2840),
    surfaceVariant = Color(0xFFFFE8EF), onSurfaceVariant = Color(0xFF9A6B80), outline = Color(0xFFC79AAE), outlineVariant = Color(0xFFFFD0DF),
    surfaceContainer = Color(0xFFFFF1F5), surfaceContainerHigh = Color(0xFFFFE8EF), surfaceContainerLow = Color.White,
    inverseSurface = Color(0xFF5A2840), inverseOnSurface = Color.White,
)

private val Type = Typography().let {
    it.copy(
        headlineMedium = it.headlineMedium.copy(fontWeight = FontWeight.ExtraBold), titleLarge = it.titleLarge.copy(fontWeight = FontWeight.Bold),
        titleMedium = it.titleMedium.copy(fontWeight = FontWeight.Bold), titleSmall = it.titleSmall.copy(fontWeight = FontWeight.Bold),
    )
}

@Composable fun FileHubTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = Light, typography = Type, content = content)
