package com.pinturinha.app.engine

import android.graphics.Bitmap
import com.pinturinha.app.domain.color.PigmentMixer
import com.pinturinha.app.domain.engine.PaperNoise
import com.pinturinha.app.domain.model.PaletteColor
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Dedicated offscreen physical watercolor layer storing 6-band spectral optical densities per pixel.
 *
 * Key visual & physical features:
 * - **Real subtractive overlap mixing**: yellow over blue produces luminous green,
 *   red over yellow produces vibrant orange, red over blue produces rich violet,
 *   computed LIVE under the child's finger while dragging.
 * - **Seamless continuous wash (zero polka-dot self-darkening)**: consecutive stamps
 *   accumulate monotonically into [activeMask] via max-blend and commit subtractively
 *   when the stroke ends or color changes.
 * - **Authentic dried-edge pooling ("backrun / pigment rim")**: a 1D edge-pooling transfer
 *   LUT elevates pigment concentration right along the outer boundary of each wash silhouette
 *   without creating internal crescent seams.
 * - **Paper tooth granulation**: pigment settles gently into valleys of the cold-press paper.
 */
class WatercolorLayer(
  val width: Int,
  val height: Int,
  private val heightmap: ByteArray,
) {

  val committedDensity = ByteArray(width * height * PigmentMixer.BAND_COUNT)
  private val activeMask = ByteArray(width * height)
  private val displayPixels = IntArray(width * height)
  val displayBitmap: Bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)

  private var activeColor: PaletteColor? = null
  private var hasActiveStroke: Boolean = false
  private var activeMinX: Int = width
  private var activeMinY: Int = height
  private var activeMaxX: Int = -1
  private var activeMaxY: Int = -1

  var hasAnyPigment: Boolean = false
    private set

  companion object {
    /**
     * 1D watercolor capillary edge-pooling transfer curve.
     * Turns a smooth monotonic alpha mask (0..255) into a classic watercolor wash profile:
     * - Steep crisp pigment-pooled rim around `raw = 24..64` (1.16x pooling!)
     * - Soft luminous glowing center (`raw = 80..150`)
     * - Richer body where firm pressure drives `raw > 165`
     */
    private val EDGE_POOLING_LUT = IntArray(256) { raw ->
      when {
        raw <= 0 -> 0
        raw < 18 -> (raw * 110) / 18
        raw < 46 -> {
          // Outer capillary pigment ring (subtle darkened backrun edge)
          val t = (raw - 18) / 28f
          val boost = sin(t * PI).toFloat() * 44f
          (110f + t * 22f + boost).roundToInt().coerceIn(0, 255)
        }
        raw < 110 -> {
          // Smooth drop into airy glowing wet interior
          val t = (raw - 46) / 64f
          (132f - t * 14f).roundToInt().coerceIn(0, 255)
        }
        else -> {
          // Heavier pressure saturates the core richer
          val t = (raw - 110) / 145f
          (118f + t * 114f).roundToInt().coerceIn(0, 255)
        }
      }
    }

    private const val TWO_PI = (PI * 2.0).toFloat()
  }

  /**
   * Stamps a soft organic multi-lobed wet watercolor dab into [activeMask] and updates
   * [displayBitmap] in-place inside the dirty bounding box with LIVE spectral mixing preview.
   */
  fun stampDab(
    cx: Float,
    cy: Float,
    radius: Float,
    pressure: Float,
    color: PaletteColor,
    seed: Int,
    undoHistory: UndoHistory? = null,
  ) {
    // If color changed mid-session while a mask is pending, commit previous color first
    if (hasActiveStroke && activeColor != null && activeColor != color) {
      commitActiveStroke(undoHistory)
    }
    activeColor = color
    hasActiveStroke = true
    hasAnyPigment = true

    val maxR = (radius * 1.14f).coerceAtLeast(3f)
    val x0 = (cx - maxR - 1f).toInt().coerceIn(0, width - 1)
    val y0 = (cy - maxR - 1f).toInt().coerceIn(0, height - 1)
    val x1 = (cx + maxR + 1f).toInt().coerceIn(0, width - 1)
    val y1 = (cy + maxR + 1f).toInt().coerceIn(0, height - 1)
    if (x0 > x1 || y0 > y1) return

    // Phase offsets for organic natural bristle-tuft silhouette
    val p1 = ((seed and 0xFF) / 255f) * TWO_PI
    val p2 = (((seed ushr 8) and 0xFF) / 255f) * TWO_PI
    val p3 = (((seed ushr 16) and 0xFF) / 255f) * TWO_PI

    // Pressure maps to translucent wash richness (light = watery glaze, firm = juicy rich wash)
    val peakMask = (108f + pressure.coerceIn(0f, 1f) * 142f).coerceIn(90f, 252f)
    val invR = 1f / radius.coerceAtLeast(2f)

    for (y in y0..y1) {
      val dy = y - cy
      val rowOffset = y * width
      for (x in x0..x1) {
        val dx = x - cx
        val dist = hypot(dx, dy)
        val baseNorm = dist * invR
        if (baseNorm > 1.16f) continue

        // Subtle organic multi-lobe edge wobble (avoids geometric vector circles)
        val angle = atan2(dy, dx)
        val wobble = 1f +
          0.070f * sin(angle * 3f + p1) +
          0.048f * cos(angle * 5f + p2) +
          0.028f * sin(angle * 7f + p3)
        val rNorm = baseNorm / wobble
        if (rNorm >= 1f) continue

        val idx = rowOffset + x
        val densityOffset = idx * PigmentMixer.BAND_COUNT
        val existingWet = hasExistingPigmentAt(densityOffset)

        // Slight capillary feathering when crossing already-painted watercolor
        val edgeExp = if (existingWet) 1.55f else 1.25f
        val falloff = smoothFalloff(rNorm, edgeExp)

        val candidate = (falloff * peakMask).roundToInt().coerceIn(0, 255)
        val prev = activeMask[idx].toInt() and 0xFF
        if (candidate > prev) {
          // Gentle wet blend when raising existing stroke coverage
          val blended = if (prev == 0) candidate else max(prev, (prev * 2 + candidate * 6) ushr 3)
          activeMask[idx] = blended.coerceIn(0, 255).toByte()

          val effectiveCov = granulatedCoverage(blended, x, y, existingWet)
          val paperShade = paperLuminanceFactor(x, y)
          displayPixels[idx] = PigmentMixer.previewGlazeToArgb(
            committed = committedDensity,
            offset = densityOffset,
            activeColor = color,
            activeCoverageByte = effectiveCov,
            paperFactor = paperShade,
          )
        }
      }
    }

    if (x0 < activeMinX) activeMinX = x0
    if (y0 < activeMinY) activeMinY = y0
    if (x1 > activeMaxX) activeMaxX = x1
    if (y1 > activeMaxY) activeMaxY = y1

    val dirtyW = x1 - x0 + 1
    val dirtyH = y1 - y0 + 1
    displayBitmap.setPixels(displayPixels, y0 * width + x0, width, x0, y0, dirtyW, dirtyH)
  }

  /**
   * Commits the live [activeMask] subtractively into [committedDensity] (with undo capture)
   * so subsequent overlapping strokes mix physically on top of this wash.
   */
  fun commitActiveStroke(undoHistory: UndoHistory?) {
    val color = activeColor
    if (!hasActiveStroke || color == null || activeMaxX < activeMinX || activeMaxY < activeMinY) {
      resetActiveBounds()
      return
    }

    val x0 = activeMinX.coerceIn(0, width - 1)
    val y0 = activeMinY.coerceIn(0, height - 1)
    val x1 = activeMaxX.coerceIn(0, width - 1)
    val y1 = activeMaxY.coerceIn(0, height - 1)

    undoHistory?.captureWatercolorRegion(
      density = committedDensity,
      bandCount = PigmentMixer.BAND_COUNT,
      canvasWidth = width,
      canvasHeight = height,
      minX = x0,
      minY = y0,
      maxX = x1,
      maxY = y1,
    )

    for (y in y0..y1) {
      val rowOffset = y * width
      for (x in x0..x1) {
        val idx = rowOffset + x
        val raw = activeMask[idx].toInt() and 0xFF
        if (raw == 0) continue
        activeMask[idx] = 0

        val dOff = idx * PigmentMixer.BAND_COUNT
        val hadPrev = hasExistingPigmentAt(dOff)
        val effCov = granulatedCoverage(raw, x, y, hadPrev)
        PigmentMixer.glazeIntoBuffer(committedDensity, dOff, color, effCov)

        val pf = paperLuminanceFactor(x, y)
        displayPixels[idx] = PigmentMixer.densityToArgb(
          d0 = committedDensity[dOff].toInt() and 0xFF,
          d1 = committedDensity[dOff + 1].toInt() and 0xFF,
          d2 = committedDensity[dOff + 2].toInt() and 0xFF,
          d3 = committedDensity[dOff + 3].toInt() and 0xFF,
          d4 = committedDensity[dOff + 4].toInt() and 0xFF,
          d5 = committedDensity[dOff + 5].toInt() and 0xFF,
          paperR = 0.992f * pf,
          paperG = 0.980f * pf,
          paperB = 0.953f * pf,
        )
      }
    }

    val dirtyW = x1 - x0 + 1
    val dirtyH = y1 - y0 + 1
    displayBitmap.setPixels(displayPixels, y0 * width + x0, width, x0, y0, dirtyW, dirtyH)
    resetActiveBounds()
  }

  /** Restores tiles captured by [UndoHistory] and refreshes their display pixels. */
  fun restoreTiles(tiles: List<UndoHistory.WatercolorTile>) {
    if (tiles.isEmpty()) return
    discardActiveStroke()
    for (tile in tiles) {
      val px = tile.tx * UndoHistory.TILE_SIZE
      val py = tile.ty * UndoHistory.TILE_SIZE
      val rowBytes = tile.width * PigmentMixer.BAND_COUNT
      for (row in 0 until tile.height) {
        val y = py + row
        val destRowOff = (y * width + px) * PigmentMixer.BAND_COUNT
        System.arraycopy(tile.density, row * rowBytes, committedDensity, destRowOff, rowBytes)
        val pixelRowOff = y * width + px
        for (col in 0 until tile.width) {
          val x = px + col
          val dOff = destRowOff + col * PigmentMixer.BAND_COUNT
          val pf = paperLuminanceFactor(x, y)
          displayPixels[pixelRowOff + col] = PigmentMixer.densityToArgb(
            d0 = committedDensity[dOff].toInt() and 0xFF,
            d1 = committedDensity[dOff + 1].toInt() and 0xFF,
            d2 = committedDensity[dOff + 2].toInt() and 0xFF,
            d3 = committedDensity[dOff + 3].toInt() and 0xFF,
            d4 = committedDensity[dOff + 4].toInt() and 0xFF,
            d5 = committedDensity[dOff + 5].toInt() and 0xFF,
            paperR = 0.992f * pf,
            paperG = 0.980f * pf,
            paperB = 0.953f * pf,
          )
        }
      }
      displayBitmap.setPixels(displayPixels, py * width + px, width, px, py, tile.width, tile.height)
    }
    recomputeHasPigment()
  }

  fun clearAll(undoHistory: UndoHistory?) {
    commitActiveStroke(null)
    if (!hasAnyPigment) return
    undoHistory?.captureWatercolorRegion(
      density = committedDensity,
      bandCount = PigmentMixer.BAND_COUNT,
      canvasWidth = width,
      canvasHeight = height,
      minX = 0,
      minY = 0,
      maxX = width - 1,
      maxY = height - 1,
    )
    committedDensity.fill(0)
    activeMask.fill(0)
    displayPixels.fill(0)
    displayBitmap.eraseColor(0)
    hasAnyPigment = false
    resetActiveBounds()
  }

  fun discardActiveStroke() {
    if (!hasActiveStroke || activeMaxX < activeMinX) {
      resetActiveBounds()
      return
    }
    val x0 = activeMinX.coerceIn(0, width - 1)
    val y0 = activeMinY.coerceIn(0, height - 1)
    val x1 = activeMaxX.coerceIn(0, width - 1)
    val y1 = activeMaxY.coerceIn(0, height - 1)
    for (y in y0..y1) {
      val rowOff = y * width
      for (x in x0..x1) {
        val idx = rowOff + x
        if (activeMask[idx] == 0.toByte()) continue
        activeMask[idx] = 0
        val dOff = idx * PigmentMixer.BAND_COUNT
        val pf = paperLuminanceFactor(x, y)
        displayPixels[idx] = PigmentMixer.densityToArgb(
          committedDensity[dOff].toInt() and 0xFF,
          committedDensity[dOff + 1].toInt() and 0xFF,
          committedDensity[dOff + 2].toInt() and 0xFF,
          committedDensity[dOff + 3].toInt() and 0xFF,
          committedDensity[dOff + 4].toInt() and 0xFF,
          committedDensity[dOff + 5].toInt() and 0xFF,
          paperR = 0.992f * pf,
          paperG = 0.980f * pf,
          paperB = 0.953f * pf,
        )
      }
    }
    displayBitmap.setPixels(displayPixels, y0 * width + x0, width, x0, y0, x1 - x0 + 1, y1 - y0 + 1)
    resetActiveBounds()
  }

  /** Copies watercolor optical densities into a resized layer (preserves drawing across orientation). */
  fun copyCenteredTo(target: WatercolorLayer) {
    commitActiveStroke(null)
    val scaleX = target.width.toFloat() / width
    val scaleY = target.height.toFloat() / height
    val scale = min(scaleX, scaleY)
    val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
    val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
    val offX = (target.width - scaledW) / 2
    val offY = (target.height - scaledH) / 2

    var any = false
    for (ty in 0 until scaledH) {
      val sy = ((ty / scale).toInt()).coerceIn(0, height - 1)
      val dy = offY + ty
      for (tx in 0 until scaledW) {
        val sx = ((tx / scale).toInt()).coerceIn(0, width - 1)
        val dx = offX + tx
        val sOff = (sy * width + sx) * PigmentMixer.BAND_COUNT
        if (!hasExistingPigmentAt(sOff)) continue
        any = true
        val dOff = (dy * target.width + dx) * PigmentMixer.BAND_COUNT
        for (b in 0 until PigmentMixer.BAND_COUNT) {
          target.committedDensity[dOff + b] = committedDensity[sOff + b]
        }
        val pf = target.paperLuminanceFactor(dx, dy)
        target.displayPixels[dy * target.width + dx] = PigmentMixer.densityToArgb(
          target.committedDensity[dOff].toInt() and 0xFF,
          target.committedDensity[dOff + 1].toInt() and 0xFF,
          target.committedDensity[dOff + 2].toInt() and 0xFF,
          target.committedDensity[dOff + 3].toInt() and 0xFF,
          target.committedDensity[dOff + 4].toInt() and 0xFF,
          target.committedDensity[dOff + 5].toInt() and 0xFF,
          paperR = 0.992f * pf,
          paperG = 0.980f * pf,
          paperB = 0.953f * pf,
        )
      }
    }
    target.hasAnyPigment = any
    if (any) {
      target.displayBitmap.setPixels(
        target.displayPixels,
        0,
        target.width,
        0,
        0,
        target.width,
        target.height,
      )
    }
  }

  fun recycle() {
    if (!displayBitmap.isRecycled) displayBitmap.recycle()
  }

  private fun granulatedCoverage(rawMask: Int, x: Int, y: Int, overExisting: Boolean): Int {
    val pooled = EDGE_POOLING_LUT[rawMask.coerceIn(0, 255)]
    val paperH = PaperNoise.sample(heightmap, x, y)
    // Pigment granules settle into the deeper valleys of cold-press paper (low paperH -> slightly richer)
    val valley = (255 - paperH) / 255f
    val granulation = if (overExisting) {
      0.80f + 0.34f * valley
    } else {
      0.74f + 0.38f * valley
    }
    return (pooled * granulation).roundToInt().coerceIn(0, 255)
  }

  private fun paperLuminanceFactor(x: Int, y: Int): Float {
    val h = PaperNoise.sample(heightmap, x, y)
    return 0.965f + (h / 255f) * 0.045f
  }

  private fun hasExistingPigmentAt(dOff: Int): Boolean {
    return (committedDensity[dOff].toInt() or
      committedDensity[dOff + 1].toInt() or
      committedDensity[dOff + 2].toInt() or
      committedDensity[dOff + 3].toInt() or
      committedDensity[dOff + 4].toInt() or
      committedDensity[dOff + 5].toInt()) != 0
  }

  private fun smoothFalloff(rNorm: Float, softness: Float): Float {
    val inv = (1f - rNorm).coerceIn(0f, 1f)
    // Smooth cubic envelope with gentle edge skirt for the pooling LUT to trace
    val smooth = inv * inv * (3f - 2f * inv)
    return if (softness > 1.3f) smooth * (0.85f + 0.15f * inv) else smooth
  }

  private fun resetActiveBounds() {
    hasActiveStroke = false
    activeColor = null
    activeMinX = width
    activeMinY = height
    activeMaxX = -1
    activeMaxY = -1
  }

  private fun recomputeHasPigment() {
    for (i in committedDensity.indices step 6) {
      if (hasExistingPigmentAt(i)) {
        hasAnyPigment = true
        return
      }
    }
    hasAnyPigment = false
  }
}
