package com.pinturinha.app.engine

import android.graphics.Bitmap
import com.pinturinha.app.domain.engine.PaperNoise
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Generates the textured warm-cream cold-press cotton paper background bitmap
 * and shares the underlying heightmap with all brushes (crayon tooth, watercolor
 * granulation, and gouache bristle skimming).
 */
class PaperTextureGenerator(
  val heightmap: ByteArray = PaperNoise.generateColdPressHeightmap(),
) {

  /**
   * Builds a warm cotton watercolor paper bitmap of size [width] x [height] with subtle
   * tactile micro-relief (top-left warm light) and an ultra-soft edge vignette.
   */
  fun createPaperBitmap(width: Int, height: Int): Bitmap {
    val safeW = width.coerceAtLeast(1)
    val safeH = height.coerceAtLeast(1)
    val pixels = IntArray(safeW * safeH)

    val halfW = safeW * 0.5f
    val halfH = safeH * 0.5f
    val maxDist = hypot(halfW, halfH).coerceAtLeast(1f)

    // Warm sunlit archival drawing paper base (#FFFBF2)
    val baseR = 255f
    val baseG = 251f
    val baseB = 242f

    for (y in 0 until safeH) {
      val rowOffset = y * safeW
      val ny = (y - halfH) / maxDist
      for (x in 0 until safeW) {
        val h = PaperNoise.sample(heightmap, x, y)
        val hRight = PaperNoise.sample(heightmap, x + 1, y)
        val hDown = PaperNoise.sample(heightmap, x, y + 1)

        // Subtle embossed cold-press relief lit softly from top-left
        val slope = ((h - hRight) + (h - hDown)) * 0.032f
        val grain = (h - 128) * 0.045f

        val nx = (x - halfW) / maxDist
        val distSq = nx * nx + ny * ny
        val vignette = 1f - (distSq * 0.038f).coerceAtMost(0.055f)

        val delta = grain + slope
        val r = ((baseR + delta) * vignette).roundToInt().coerceIn(220, 255)
        val g = ((baseG + delta * 0.96f) * vignette).roundToInt().coerceIn(214, 253)
        val b = ((baseB + delta * 0.90f) * vignette).roundToInt().coerceIn(202, 246)
        pixels[rowOffset + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
      }
    }

    return Bitmap.createBitmap(safeW, safeH, Bitmap.Config.ARGB_8888).apply {
      setPixels(pixels, 0, safeW, 0, 0, safeW, safeH)
    }
  }
}
