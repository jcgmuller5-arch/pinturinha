package com.pinturinha.app.engine

import com.pinturinha.app.domain.engine.PaperNoise
import com.pinturinha.app.domain.model.PaletteColor
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Live falling loose sand grain animated transiently over the painting surface
 * before gently settling onto the media layer.
 */
data class SandParticle(
  var x: Float,
  var y: Float,
  var vx: Float,
  var vy: Float,
  var radiusPx: Float,
  var argb: Int,
  var lifeSec: Float,
  val maxLifeSec: Float,
  val settlesOnEnd: Boolean,
)

/**
 * Dirty integer bounding box mutated by a brush dab stamp.
 */
class DirtyRect {
  var minX: Int = Int.MAX_VALUE
  var minY: Int = Int.MAX_VALUE
  var maxX: Int = Int.MIN_VALUE
  var maxY: Int = Int.MIN_VALUE

  val isValid: Boolean get() = maxX >= minX && maxY >= minY

  fun reset() {
    minX = Int.MAX_VALUE
    minY = Int.MAX_VALUE
    maxX = Int.MIN_VALUE
    maxY = Int.MIN_VALUE
  }

  fun expand(x0: Int, y0: Int, x1: Int, y1: Int) {
    if (x0 < minX) minX = x0
    if (y0 < minY) minY = y0
    if (x1 > maxX) maxX = x1
    if (y1 > maxY) maxY = y1
  }
}

/**
 * Direct-pixel tactile stamp renderers for **Guache** (Gouache), **Giz de Cera** (Wax Crayon),
 * and **Areia** (Colored Craft Sand). (Watercolor is handled spectrally by [WatercolorLayer].)
 */
class MediaBrushRenderers(
  private val heightmap: ByteArray,
) {

  private var rngState: Int = 0x13579BDF

  private fun nextRandInt(): Int {
    var x = rngState
    x = x xor (x shl 13)
    x = x xor (x ushr 17)
    x = x xor (x shl 5)
    rngState = x
    return x
  }

  private fun nextFloat01(): Float = ((nextRandInt() ushr 8) and 0xFFFFFF) / 16777215f

  /**
   * **Guache (Gouache)**: Thick, creamy, rich semi-opaque matte paint with angled
   * bristle striations and subtle 3D impasto ridge highlights/shadows.
   */
  fun stampGouache(
    pixels: IntArray,
    width: Int,
    height: Int,
    cx: Float,
    cy: Float,
    radius: Float,
    pressure: Float,
    directionRad: Float,
    color: PaletteColor,
    undoHistory: UndoHistory?,
    dirty: DirtyRect,
  ) {
    val r = radius.coerceAtLeast(4f)
    val pad = (r * 1.18f).toInt() + 2
    val x0 = (cx - pad).toInt().coerceIn(0, width - 1)
    val y0 = (cy - pad).toInt().coerceIn(0, height - 1)
    val x1 = (cx + pad).toInt().coerceIn(0, width - 1)
    val y1 = (cy + pad).toInt().coerceIn(0, height - 1)
    if (x0 > x1 || y0 > y1) return

    undoHistory?.captureMediaRegion(pixels, width, height, x0, y0, x1, y1)

    val cosA = cos(-directionRad)
    val sinA = sin(-directionRad)

    // Slightly flattened plush oval brush tip perpendicular to travel
    val rx = r * 0.78f
    val ry = r * 1.08f
    val invRx = 1f / rx.coerceAtLeast(2f)
    val invRy = 1f / ry.coerceAtLeast(2f)

    val baseR = color.redChannel
    val baseG = color.greenChannel
    val baseB = color.blueChannel
    val hiR = (color.highlightArgb ushr 16) and 0xFF
    val hiG = (color.highlightArgb ushr 8) and 0xFF
    val hiB = color.highlightArgb and 0xFF
    val shR = (color.shadowArgb ushr 16) and 0xFF
    val shG = (color.shadowArgb ushr 8) and 0xFF
    val shB = color.shadowArgb and 0xFF

    val opacityScale = (0.64f + pressure.coerceIn(0f, 1f) * 0.34f).coerceIn(0.60f, 0.98f)
    val bristleFreq = (11f / r.coerceAtLeast(8f)) * PI.toFloat()

    for (y in y0..y1) {
      val dy = y - cy
      val rowOff = y * width
      for (x in x0..x1) {
        val dx = x - cx
        // Rotate into stroke-local coordinates (lx along stroke, ly across bristle width)
        val lx = dx * cosA - dy * sinA
        val ly = dx * sinA + dy * cosA

        val nx = lx * invRx
        val ny = ly * invRy
        val distSq = nx * nx + ny * ny
        if (distSq >= 1.0f) continue

        // Deterministic multi-frequency bristle rake profile across the brush width
        val bristleWave = sin(ly * bristleFreq * 1.35f) * 0.55f +
          cos(ly * bristleFreq * 2.9f + 0.7f) * 0.30f +
          sin(ly * bristleFreq * 5.2f - 1.1f) * 0.15f

        val dist = sqrt(distSq)
        // Outer rim gently breaks up along individual bristle ends & paper peaks
        val edgeMask = ((1f - dist) / 0.28f).coerceIn(0f, 1f)
        val bristleBreakup = if (dist > 0.62f) {
          val tooth = PaperNoise.sample(heightmap, x, y) / 255f
          val bristleEdge = (0.72f + bristleWave * 0.36f + (pressure - 0.5f) * 0.25f)
          ((edgeMask * bristleEdge * (0.76f + 0.34f * tooth))).coerceIn(0f, 1f)
        } else {
          // Creamy full-bodied center with light bristle valley thinning on low pressure
          (0.90f + bristleWave * (0.14f * (1.15f - pressure))).coerceIn(0.68f, 1f)
        }

        val alpha = (bristleBreakup * opacityScale * 255f).roundToInt().coerceIn(0, 255)
        if (alpha <= 4) continue

        // Subtle matte impasto highlight/shadow along bristle ridges
        val ridge = bristleWave * (0.16f + 0.08f * pressure)
        val pr: Int
        val pg: Int
        val pb: Int
        if (ridge > 0f) {
          val t = (ridge * 0.55f).coerceIn(0f, 0.24f)
          pr = lerpInt(baseR, hiR, t)
          pg = lerpInt(baseG, hiG, t)
          pb = lerpInt(baseB, hiB, t)
        } else {
          val t = (-ridge * 0.45f).coerceIn(0f, 0.20f)
          pr = lerpInt(baseR, shR, t)
          pg = lerpInt(baseG, shG, t)
          pb = lerpInt(baseB, shB, t)
        }

        val idx = rowOff + x
        pixels[idx] = blendOverStraight(pixels[idx], pr, pg, pb, alpha)
      }
    }

    dirty.expand(x0, y0, x1, y1)
  }

  /**
   * **Giz de Cera (Wax Crayon)**: Authentic bumpy waxy pigment catching the rough peaks
   * of cold-press drawing paper. Light touches show airy grainy white speckles; pressing firmly
   * squishes rich saturated wax deep into the paper valleys, with occasional loose wax flecks.
   */
  fun stampCrayon(
    pixels: IntArray,
    width: Int,
    height: Int,
    cx: Float,
    cy: Float,
    radius: Float,
    pressure: Float,
    directionRad: Float,
    color: PaletteColor,
    undoHistory: UndoHistory?,
    dirty: DirtyRect,
  ) {
    val r = radius.coerceAtLeast(3.5f)
    val pad = (r * 1.24f).toInt() + 2
    val x0 = (cx - pad).toInt().coerceIn(0, width - 1)
    val y0 = (cy - pad).toInt().coerceIn(0, height - 1)
    val x1 = (cx + pad).toInt().coerceIn(0, width - 1)
    val y1 = (cy + pad).toInt().coerceIn(0, height - 1)
    if (x0 > x1 || y0 > y1) return

    undoHistory?.captureMediaRegion(pixels, width, height, x0, y0, x1, y1)

    val clampedP = pressure.coerceIn(0.08f, 1f)
    // Threshold drops with higher pressure -> fills more paper valleys!
    val baseThreshold = 192f - clampedP * 144f
    val softness = 46f + (1f - clampedP) * 26f
    val invSoftness = 1f / softness
    val invR = 1f / r

    val cosA = cos(-directionRad)
    val sinA = sin(-directionRad)

    val baseR = color.redChannel
    val baseG = color.greenChannel
    val baseB = color.blueChannel
    val maxAlpha = (0.58f + clampedP * 0.40f) * 255f

    for (y in y0..y1) {
      val dy = y - cy
      val rowOff = y * width
      for (x in x0..x1) {
        val dx = x - cx
        val lx = dx * cosA - dy * sinA
        val ly = dx * sinA + dy * cosA

        // Slightly rounded-squarish worn wax tip shape
        val adx = abs(lx * invR)
        val ady = abs(ly * invR)
        val tipDist = hypot(adx, ady) * 0.84f + max(adx, ady) * 0.16f
        if (tipDist >= 1.06f) continue

        // Combine primary paper heightmap with a fine offset sample to break any regularity
        val h1 = PaperNoise.sample(heightmap, x, y)
        val h2 = PaperNoise.sample(heightmap, (x * 2) + 37, (y * 2) + 91)
        val tooth = h1 * 0.72f + h2 * 0.28f

        // Subtle waxy micro-banding across the crayon tip face
        val waxBand = sin(ly * 0.75f) * 14f

        // Outer edge requires higher paper peak so border breaks up into authentic dry grit
        val edgePenalty = (tipDist * tipDist) * 112f
        val effectiveHeight = tooth + waxBand - edgePenalty

        val coverage = ((effectiveHeight - baseThreshold) * invSoftness).coerceIn(0f, 1f)
        if (coverage <= 0.02f) continue

        // Small crisp stochastic speckle modulation
        val hash = ((x * 73856093) xor (y * 19349663)) and 0xFF
        val waxJitter = 0.88f + (hash / 255f) * 0.20f
        val alpha = (coverage * coverage * (3f - 2f * coverage) * maxAlpha * waxJitter)
          .roundToInt()
          .coerceIn(0, 255)
        if (alpha <= 5) continue

        // Tiny warm-matte tonal variation from wax clump density
        val shadeDelta = ((tooth - 128f) * 0.09f).roundToInt()
        val pr = (baseR + shadeDelta).coerceIn(0, 255)
        val pg = (baseG + shadeDelta).coerceIn(0, 255)
        val pb = (baseB + shadeDelta).coerceIn(0, 255)

        val idx = rowOff + x
        pixels[idx] = blendOverStraight(pixels[idx], pr, pg, pb, alpha)
      }
    }

    // Occasional tiny loose wax crumbs along firm strokes
    if (clampedP > 0.45f && nextFloat01() < 0.35f) {
      val crumbs = 1 + (nextRandInt() and 1)
      repeat(crumbs) {
        val ang = nextFloat01() * (PI.toFloat() * 2f)
        val d = r * (0.85f + nextFloat01() * 0.35f)
        val gx = (cx + cos(ang) * d).roundToInt()
        val gy = (cy + sin(ang) * d).roundToInt()
        if (gx in x0..x1 && gy in y0..y1) {
          val a = (110 + (nextRandInt() and 0x5F)).coerceAtMost(220)
          pixels[gy * width + gx] = blendOverStraight(pixels[gy * width + gx], baseR, baseG, baseB, a)
        }
      }
    }

    dirty.expand(x0, y0, x1, y1)
  }

  /**
   * **Areia (Colored Craft Sand)**: Scatters hundreds of sparkling textured mineral grains
   * with micro drop-shadows for 3D raised relief, plus spawns playful loose tumbling [SandParticle]s.
   */
  fun stampSand(
    pixels: IntArray,
    width: Int,
    height: Int,
    cx: Float,
    cy: Float,
    radius: Float,
    pressure: Float,
    velocityX: Float,
    velocityY: Float,
    color: PaletteColor,
    undoHistory: UndoHistory?,
    dirty: DirtyRect,
    particlesOut: MutableList<SandParticle>,
    maxParticles: Int = 220,
  ) {
    val r = radius.coerceAtLeast(6f)
    val scatterR = r * 1.18f
    val pad = scatterR.toInt() + 4
    val x0 = (cx - pad).toInt().coerceIn(0, width - 1)
    val y0 = (cy - pad).toInt().coerceIn(0, height - 1)
    val x1 = (cx + pad).toInt().coerceIn(0, width - 1)
    val y1 = (cy + pad).toInt().coerceIn(0, height - 1)
    if (x0 > x1 || y0 > y1) return

    undoHistory?.captureMediaRegion(pixels, width, height, x0, y0, x1, y1)

    val baseR = color.redChannel
    val baseG = color.greenChannel
    val baseB = color.blueChannel
    val hiR = (color.highlightArgb ushr 16) and 0xFF
    val hiG = (color.highlightArgb ushr 8) and 0xFF
    val hiB = color.highlightArgb and 0xFF
    val shR = (color.shadowArgb ushr 16) and 0xFF
    val shG = (color.shadowArgb ushr 8) and 0xFF
    val shB = color.shadowArgb and 0xFF

    // Grain count scales naturally with brush area & finger pressure
    val clampedP = pressure.coerceIn(0.1f, 1f)
    val grainCount = ((r * r) * (0.085f + clampedP * 0.145f)).roundToInt().coerceIn(24, 340)

    for (i in 0 until grainCount) {
      // Bell-shaped radial pile: thicker mound in the middle, soft scattered grains at edges
      val u1 = nextFloat01()
      val u2 = nextFloat01()
      val radial = (u1 + u2) * 0.5f * scatterR
      val angle = nextFloat01() * (PI.toFloat() * 2f)
      val gx = (cx + cos(angle) * radial).roundToInt()
      val gy = (cy + sin(angle) * radial).roundToInt()
      if (gx !in 0 until width || gy !in 0 until height) continue

      val roll = nextFloat01()
      val gr: Int
      val gg: Int
      val gb: Int
      val grainAlpha: Int
      val isLargeGrain = roll > 0.72f

      when {
        // ~7.5% sparkling crystalline quartz/mica glints
        roll < 0.075f -> {
          gr = lerpInt(hiR, 255, 0.58f)
          gg = lerpInt(hiG, 252, 0.58f)
          gb = lerpInt(hiB, 240, 0.55f)
          grainAlpha = 248
        }
        // ~14% warm pale quartz speckles so sand looks richly natural
        roll < 0.215f -> {
          gr = lerpInt(baseR, 244, 0.34f)
          gg = lerpInt(baseG, 234, 0.34f)
          gb = lerpInt(baseB, 212, 0.32f)
          grainAlpha = 225
        }
        // ~24% darker tumbled grains for crunchy granular depth
        roll < 0.455f -> {
          val t = 0.22f + nextFloat01() * 0.32f
          gr = lerpInt(baseR, shR, t)
          gg = lerpInt(baseG, shG, t)
          gb = lerpInt(baseB, shB, t)
          grainAlpha = 235
        }
        // Core vibrant colored sand grains with natural luminance variation
        else -> {
          val jitter = ((nextFloat01() - 0.5f) * 38f).roundToInt()
          gr = (baseR + jitter).coerceIn(0, 255)
          gg = (baseG + jitter).coerceIn(0, 255)
          gb = (baseB + jitter).coerceIn(0, 255)
          grainAlpha = 215 + (nextRandInt() and 0x27)
        }
      }

      // Tiny 1px lower-right shadow beneath raised grains (pseudo-3D craft sand texture!)
      if (isLargeGrain && gx + 1 < width && gy + 1 < height) {
        val sIdx = (gy + 1) * width + (gx + 1)
        pixels[sIdx] = blendOverStraight(pixels[sIdx], shR / 2, shG / 2, shB / 2, 72)
      }

      val idx = gy * width + gx
      pixels[idx] = blendOverStraight(pixels[idx], gr, gg, gb, grainAlpha)

      // Larger sand pebbles occupy a crisp 2px cluster
      if (isLargeGrain && gx + 1 < width) {
        pixels[idx + 1] = blendOverStraight(pixels[idx + 1], gr, gg, gb, (grainAlpha * 3) ushr 2)
      }
      if (roll > 0.89f && gy + 1 < height) {
        val belowIdx = (gy + 1) * width + gx
        pixels[belowIdx] = blendOverStraight(pixels[belowIdx], gr, gg, gb, (grainAlpha * 2) ushr 2)
      }
    }

    // Spawn 1..3 joyful loose tumbling sand particles that drift downward under gravity
    if (particlesOut.size < maxParticles && nextFloat01() < 0.65f) {
      val count = if (clampedP > 0.6f) 2 else 1
      repeat(count) {
        if (particlesOut.size >= maxParticles) return@repeat
        val ang = nextFloat01() * (PI.toFloat() * 2f)
        val dist = nextFloat01() * r * 0.9f
        val isSparkle = nextFloat01() < 0.25f
        val pArgb = if (isSparkle) {
          (0xFF shl 24) or
            (lerpInt(hiR, 255, 0.65f) shl 16) or
            (lerpInt(hiG, 252, 0.65f) shl 8) or
            lerpInt(hiB, 238, 0.60f)
        } else {
          color.argb
        }
        val maxLife = 0.24f + nextFloat01() * 0.34f
        particlesOut.add(
          SandParticle(
            x = cx + cos(ang) * dist,
            y = cy + sin(ang) * dist,
            vx = velocityX * 0.08f + (nextFloat01() - 0.5f) * 95f,
            vy = velocityY * 0.05f - nextFloat01() * 32f + 18f,
            radiusPx = if (isSparkle) 2.2f else 1.4f + nextFloat01() * 1.4f,
            argb = pArgb,
            lifeSec = 0f,
            maxLifeSec = maxLife,
            settlesOnEnd = nextFloat01() < 0.65f,
          ),
        )
      }
    }

    dirty.expand(x0, y0, x1, y1)
  }

  /** Deposits a single settled loose sand grain gently onto [pixels]. */
  fun settleSandGrain(
    pixels: IntArray,
    width: Int,
    height: Int,
    x: Float,
    y: Float,
    argb: Int,
    dirty: DirtyRect,
  ) {
    val gx = x.roundToInt()
    val gy = y.roundToInt()
    if (gx !in 0 until width - 1 || gy !in 0 until height - 1) return
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    val idx = gy * width + gx
    pixels[idx] = blendOverStraight(pixels[idx], r, g, b, 210)
    pixels[idx + 1] = blendOverStraight(pixels[idx + 1], r, g, b, 110)
    dirty.expand(gx, gy, gx + 1, gy)
  }

  private fun lerpInt(a: Int, b: Int, t: Float): Int =
    (a + (b - a) * t).roundToInt().coerceIn(0, 255)

  /**
   * Fast straight-alpha Porter-Duff SRC_OVER blend for ARGB_8888 integer pixel buffers.
   */
  private fun blendOverStraight(dst: Int, sr: Int, sg: Int, sb: Int, sa: Int): Int {
    if (sa >= 255) return (0xFF shl 24) or (sr shl 16) or (sg shl 8) or sb
    val da = (dst ushr 24) and 0xFF
    if (da == 0) return (sa shl 24) or (sr shl 16) or (sg shl 8) or sb

    val invSa = 255 - sa
    val outA = sa + ((da * invSa + 127) / 255)
    if (outA == 0) return 0

    val dr = (dst ushr 16) and 0xFF
    val dg = (dst ushr 8) and 0xFF
    val db = dst and 0xFF

    val dstWeight = (da * invSa + 127) / 255
    val or = (sr * sa + dr * dstWeight + (outA ushr 1)) / outA
    val og = (sg * sa + dg * dstWeight + (outA ushr 1)) / outA
    val ob = (sb * sa + db * dstWeight + (outA ushr 1)) / outA

    return (outA shl 24) or
      (min(255, or) shl 16) or
      (min(255, og) shl 8) or
      min(255, ob)
  }
}
