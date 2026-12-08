package com.pinturinha.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable

private val PinturinhaColorScheme = lightColorScheme(
  primary = SoftSkyAccent,
  secondary = SoftPeachAccent,
  tertiary = SaveLeafGreen,
  background = DeskCreamTop,
  surface = TraySurface,
  onBackground = WarmInk,
  onSurface = WarmInk,
  outlineVariant = TrayBorder,
)

@Composable
fun PinturinhaTheme(
  content: @Composable () -> Unit,
) {
  MaterialTheme(
    colorScheme = PinturinhaColorScheme,
    typography = PinturinhaTypography,
    content = content,
  )
}
