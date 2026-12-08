package com.pinturinha.app.domain.engine

import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * Deterministic, seamlessly tileable procedural cold-press art paper heightmap generator.
 *
 * Used across the entire painting stack:
 * - Visual cotton paper background texture
 * - Wax crayon tooth masking (light pressure catches only paper peaks; firm press fills valleys)
 * - Watercolor granulation (pigment settles gently into paper valleys)
 * - Gouache dry-edge bristle skimming
 */
object PaperNoise {

  const val TILE_SIZE: Int = 256
  const val TILE_MASK: Int = TILE_SIZE - 1

  /**
   * Generates a seamlessly tileable [TILE_SIZE] x [TILE_SIZE] heightmap (`0..255`).
   * Higher values represent raised cold-press paper bumps; lower values represent recessed valleys.
   */
  fun generateColdPressHeightmap(seed: Int = 0x51A7BEEF): ByteArray {
    val out = ByteArray(TILE_SIZE * TILE_SIZE)
    for (y in 0 until TILE_SIZE) {
      for (x in 0 until TILE_SIZE) {
        // 4 periodic octaves simulating natural pressed cotton pulp
        val coarse = tileValueNoise(x / 32f, y / 32f, 8, seed)
        val medium = tileValueNoise(x / 12.8f, y / 12.8f, 20, seed xor 0x27D4EB2D)
        val fineTooth = tileValueNoise(x / 4f, y / 4f, 64, seed xor 0x165667B1)
        val microGrain = tileValueNoise(x / 2f, y / 2f, 128, seed xor 0x7FEB352D)

        // Subtle anisotropic horizontal/vertical cotton fibers
        val fiberH = tileValueNoise(x / 16f, y / 2f, 16, 128, seed xor 0x3C6EF372)
        val fiberV = tileValueNoise(x / 2f, y / 16f, 128, 16, seed xor 0x6A09E667)

        val raw = coarse * 0.14f +
          medium * 0.24f +
          fineTooth * 0.34f +
          microGrain * 0.16f +
          (fiberH + fiberV) * 0.06f

        // Slight S-curve contrast so crayon tooth reads crisply like real drawing paper
        val centered = ((raw - 0.5f) * 1.48f + 0.5f).coerceIn(0f, 1f)
        out[y * TILE_SIZE + x] = (centered * 255f).roundToInt().coerceIn(0, 255).toByte()
      }
    }
    return out
  }

  /** Fast wrapped height lookup (`0..255`) at any canvas pixel coordinate. */
  fun sample(heightmap: ByteArray, x: Int, y: Int): Int {
    val tx = x and TILE_MASK
    val ty = y and TILE_MASK
    return heightmap[(ty shl 8) or tx].toInt() and 0xFF
  }

  private fun tileValueNoise(fx: Float, fy: Float, period: Int, seed: Int): Float =
    tileValueNoise(fx, fy, period, period, seed)

  private fun tileValueNoise(
    fx: Float,
    fy: Float,
    periodX: Int,
    periodY: Int,
    seed: Int,
  ): Float {
    val ix = floor(fx).toInt()
    val iy = floor(fy).toInt()
    val tx = smoothstep(fx - ix)
    val ty = smoothstep(fy - iy)

    val x0 = Math.floorMod(ix, periodX)
    val x1 = (x0 + 1) % periodX
    val y0 = Math.floorMod(iy, periodY)
    val y1 = (y0 + 1) % periodY

    val v00 = hash01(x0, y0, seed)
    val v10 = hash01(x1, y0, seed)
    val v01 = hash01(x0, y1, seed)
    val v11 = hash01(x1, y1, seed)

    val top = v00 + (v10 - v00) * tx
    val bottom = v01 + (v11 - v01) * tx
    return top + (bottom - top) * ty
  }

  private fun smoothstep(t: Float): Float = t * t * (3f - 2f * t)

  private fun hash01(x: Int, y: Int, seed: Int): Float {
    var h = seed xor (x * 374761393) xor (y * 668265263)
    h = (h xor (h ushr 13)) * 1274126177
    h = h xor (h ushr 16)
    return (h and 0x00FFFFFF) / 16777215f
  }
}
