package com.pinturinha.app.domain.model

/**
 * The four physical art media available in Pinturinha.
 * Sizing constants are calibrated in dp so strokes feel generous and joyful
 * on both compact phones and large tablets for 3-year-old hands.
 */
enum class BrushType(
  val minRadiusDp: Float,
  val maxRadiusDp: Float,
  val spacingFraction: Float,
  val hapticStepDp: Float,
  val baseOpacity: Float,
) {
  /** Thick, creamy, semi-opaque tempera/gouache paint with bristle ridges. */
  GOUACHE(
    minRadiusDp = 12f,
    maxRadiusDp = 34f,
    spacingFraction = 0.16f,
    hapticStepDp = 28f,
    baseOpacity = 0.94f,
  ),

  /** Translucent wet watercolor with physical spectral overlap mixing & granulation. */
  WATERCOLOR(
    minRadiusDp = 16f,
    maxRadiusDp = 44f,
    spacingFraction = 0.20f,
    hapticStepDp = 42f,
    baseOpacity = 0.58f,
  ),

  /** Sparkling granular colored craft sand with tumbling loose grains. */
  SAND(
    minRadiusDp = 14f,
    maxRadiusDp = 38f,
    spacingFraction = 0.24f,
    hapticStepDp = 10f,
    baseOpacity = 1.0f,
  ),

  /** Textured wax crayon catching the rough peaks of cold-press drawing paper. */
  CRAYON(
    minRadiusDp = 10f,
    maxRadiusDp = 28f,
    spacingFraction = 0.14f,
    hapticStepDp = 11f,
    baseOpacity = 0.92f,
  );

  /** Interpolates stroke radius in pixels using a friendly ease curve on [pressure]. */
  fun radiusPx(pressure: Float, density: Float): Float {
    val clamped = pressure.coerceIn(0f, 1f)
    // Gentle quadratic curve so light touches stay clearly visible for toddlers,
    // while pressing firmly creates a rewarding wide stroke.
    val shaped = 0.25f * clamped + 0.75f * clamped * clamped
    val radiusDp = minRadiusDp + (maxRadiusDp - minRadiusDp) * shaped
    return radiusDp * density
  }
}
