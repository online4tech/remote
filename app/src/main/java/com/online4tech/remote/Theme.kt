package com.online4tech.remote

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

object O4T {
    val Bg = Color(0xFF050B1A)
    val Bg2 = Color(0xFF0A1633)
    val Surface = Color(0xFF0B1A3A)
    val SurfaceHi = Color(0xFF10265A)
    val Border = Color(0xFF1E5BFF)
    val Blue = Color(0xFF1F6BFF)
    val Cyan = Color(0xFF2CC8FF)
    val Green = Color(0xFF2EE45A)
    val Red = Color(0xFFFF4D5E)
    val Amber = Color(0xFFFFB020)
    val Text = Color(0xFFE8F0FF)
    val Muted = Color(0xFF8AA0C8)
    val screen = Brush.verticalGradient(listOf(Bg2, Bg))
}

private val scheme = darkColorScheme(
    primary = O4T.Blue,
    onPrimary = Color.White,
    secondary = O4T.Cyan,
    background = O4T.Bg,
    onBackground = O4T.Text,
    surface = O4T.Surface,
    onSurface = O4T.Text,
    error = O4T.Red
)

@Composable
fun O4TTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}
