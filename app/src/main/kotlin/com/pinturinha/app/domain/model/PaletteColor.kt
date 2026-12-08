package com.pinturinha.app.domain.model

/**
 * The 8 joyful colors available in Pinturinha:
 * the 7 classic rainbow colors (Vermelho, Laranja, Amarelo, Verde, Azul, Anil, Violeta)
 * plus rich charcoal Black (Preto).
 */
enum class PaletteColor(
  val argb: Int,
  val highlightArgb: Int,
  val shadowArgb: Int,
  val isDark: Boolean = false,
) {
  RED(
    argb = 0xFFE62E2D.toInt(),
    highlightArgb = 0xFFFF6B6A.toInt(),
    shadowArgb = 0xFFA81919.toInt(),
  ),
  ORANGE(
    argb = 0xFFFF7A00.toInt(),
    highlightArgb = 0xFFFFAE52.toInt(),
    shadowArgb = 0xFFC45600.toInt(),
  ),
  YELLOW(
    argb = 0xFFFFD400.toInt(),
    highlightArgb = 0xFFFFED78.toInt(),
    shadowArgb = 0xFFD1A200.toInt(),
  ),
  GREEN(
    argb = 0xFF1BB954.toInt(),
    highlightArgb = 0xFF63E08E.toInt(),
    shadowArgb = 0xFF0E7E36.toInt(),
  ),
  BLUE(
    argb = 0xFF1976F3.toInt(),
    highlightArgb = 0xFF6AB0FF.toInt(),
    shadowArgb = 0xFF0D4CA6.toInt(),
  ),
  INDIGO(
    argb = 0xFF3F37C9.toInt(),
    highlightArgb = 0xFF7B74F2.toInt(),
    shadowArgb = 0xFF241E8A.toInt(),
    isDark = true,
  ),
  VIOLET(
    argb = 0xFF9B30FF.toInt(),
    highlightArgb = 0xFFC582FF.toInt(),
    shadowArgb = 0xFF6513B8.toInt(),
    isDark = true,
  ),
  BLACK(
    argb = 0xFF23202A.toInt(),
    highlightArgb = 0xFF565166.toInt(),
    shadowArgb = 0xFF0E0C12.toInt(),
    isDark = true,
  );

  val redChannel: Int get() = (argb ushr 16) and 0xFF
  val greenChannel: Int get() = (argb ushr 8) and 0xFF
  val blueChannel: Int get() = argb and 0xFF
}
