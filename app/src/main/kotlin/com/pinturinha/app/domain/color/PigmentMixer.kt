package com.pinturinha.app.domain.color

import com.pinturinha.app.domain.model.PaletteColor
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Physically-inspired 6-band spectral subtractive pigment mixer (Beer-Lambert / Kubelka-Munk
 * translucent glazing approximation over luminous cotton watercolor paper).
 *
 * Unlike naive RGB alpha blending (where Yellow + Blue turns muddy gray), stacking optical
 * absorption depths across 6 visible wavelength bands naturally produces vibrant real-world
 * watercolor mixtures:
 * - Yellow + Blue  -> luminous Emerald / Leaf Green
 * - Red + Yellow   -> warm Tangerine Orange
 * - Red + Blue     -> rich Royal Purple / Violet
 * - Green + Red    -> warm natural Earth Brown
 * - Indigo + Yellow -> deep Forest / Teal Green
 *
 * Each pixel in the watercolor layer stores 6 fixed-point optical density bytes (0..255),
 * mapping linearly to absorption depth [0.0, MAX_OPTICAL_DEPTH].
 */
object PigmentMixer {

  const val BAND_COUNT: Int = 6

  /** Maximum stored Beer-Lambert absorption depth per spectral band (byte value 255). */
  private const val MAX_OPTICAL_DEPTH: Float = 4.2f

  /** Maximum single-pass glaze density stored in pigment profiles (0..255 scale). */
  private const val UNIT_GLAZE_SCALE: Float = 255f / MAX_OPTICAL_DEPTH

  /**
   * 6 visible wavelength bands:
   * - b0: Deep Violet  (~425 nm) - includes CIE secondary red lobe so violet/purple stays rich
   * - b1: Pure Blue    (~465 nm)
   * - b2: Cyan-Green   (~510 nm)
   * - b3: Yellow-Green (~555 nm)
   * - b4: Warm Amber   (~600 nm)
   * - b5: Deep Red     (~655 nm)
   *
   * Each linear sRGB row sums strictly to 1.0 so zero optical density yields pure white (1, 1, 1).
   */
  private val R_WEIGHTS = floatArrayOf(0.18f, 0.00f, 0.00f, 0.15f, 0.32f, 0.35f)
  private val G_WEIGHTS = floatArrayOf(0.00f, 0.02f, 0.41f, 0.45f, 0.12f, 0.00f)
  private val B_WEIGHTS = floatArrayOf(0.36f, 0.56f, 0.08f, 0.00f, 0.00f, 0.00f)

  /**
   * Unit-glaze spectral transmittance curves tuned to resemble joyful artist watercolor pigments
   * (e.g. Quinacridone Red, Pyrrol Orange, Hansa Yellow, Viridian/Sap Green, Ultramarine/Cobalt
   * Blue, Indanthrone Indigo, Dioxazine Violet, Ivory/Lamp Black).
   */
  private val unitTransmittance: Array<FloatArray> = Array(PaletteColor.entries.size) { idx ->
    when (PaletteColor.entries[idx]) {
      // Quinacridone / Carmine Red: strong far-red & subtle violet pass so Red + Blue -> Purple
      PaletteColor.RED -> floatArrayOf(0.26f, 0.025f, 0.018f, 0.055f, 0.48f, 0.96f)
      // Pyrrol Orange: transmits warm amber/red + yellow-green
      PaletteColor.ORANGE -> floatArrayOf(0.015f, 0.012f, 0.05f, 0.42f, 0.94f, 0.97f)
      // Hansa Yellow: blocks violet/blue sharply while transmitting green & red -> crisp Yellow+Blue=Green
      PaletteColor.YELLOW -> floatArrayOf(0.012f, 0.012f, 0.72f, 0.985f, 0.985f, 0.975f)
      // Sap / Leaf Green: luminous green peak across cyan-green and yellow-green
      PaletteColor.GREEN -> floatArrayOf(0.025f, 0.09f, 0.80f, 0.84f, 0.11f, 0.03f)
      // Cobalt / Sky Blue: high violet & blue + generous cyan-green tail -> luminous Yellow+Blue=Green
      PaletteColor.BLUE -> floatArrayOf(0.86f, 0.96f, 0.62f, 0.19f, 0.025f, 0.02f)
      // Indanthrone Indigo: deeper blue-violet with moderate green pass
      PaletteColor.INDIGO -> floatArrayOf(0.68f, 0.66f, 0.24f, 0.06f, 0.018f, 0.02f)
      // Dioxazine Violet: luminous violet & far-red pass, absorbs middle green strongly
      PaletteColor.VIOLET -> floatArrayOf(0.88f, 0.42f, 0.04f, 0.03f, 0.12f, 0.46f)
      // Ivory / Charcoal Black: gentle neutral absorption with slight cool-warm balance
      PaletteColor.BLACK -> floatArrayOf(0.07f, 0.065f, 0.065f, 0.065f, 0.065f, 0.07f)
    }
  }

  /**
   * Precomputed fixed-point optical absorption vectors (`-ln(T)` scaled to byte density space).
   * One "full unit" wash deposit adds `absorptionFixed[color][band]` to the pixel's density.
   */
  private val absorptionFixed: Array<IntArray> = Array(PaletteColor.entries.size) { idx ->
    val t = unitTransmittance[idx]
    IntArray(BAND_COUNT) { b ->
      val depth = -ln(t[b].coerceIn(0.005f, 0.999f))
      (depth * UNIT_GLAZE_SCALE * 0.56f).roundToInt().coerceIn(0, 220)
    }
  }

  /** Precomputed `exp(-density)` lookup table for all 256 byte optical density values. */
  private val transmittanceLut = FloatArray(256) { byteVal ->
    val depth = (byteVal / 255f) * MAX_OPTICAL_DEPTH
    exp(-depth)
  }

  /** Precomputed linear [0..1] -> sRGB byte [0..255] lookup table (1025 entries for smooth gradients). */
  private const val SRGB_LUT_SIZE = 1024
  private val linearToSrgbLut = IntArray(SRGB_LUT_SIZE + 1) { i ->
    val linear = i / SRGB_LUT_SIZE.toFloat()
    val srgb = if (linear <= 0.0031308f) {
      12.92f * linear
    } else {
      1.055f * linear.pow(1f / 2.4f) - 0.055f
    }
    (srgb * 255f).roundToInt().coerceIn(0, 255)
  }

  /** Returns the 6-band fixed-point absorption array for [color]. */
  fun absorptionFor(color: PaletteColor): IntArray = absorptionFixed[color.ordinal]

  /**
   * Computes pixel density in [0..255] after laying a wet glaze of [color] with [coverageByte]
   * (`0..255`, where `255` = full juicy watercolor glaze) over an existing 6-band density slice.
   *
   * Includes a gentle physical **wet-brush lifting** term (~14% at full glaze) so a child painting
   * bright yellow right over thick dark blue lifts a tiny bit of surface pigment and sees
   * luminous green immediately instead of near-black.
   */
  fun glazeIntoBuffer(
    dest: ByteArray,
    offset: Int,
    color: PaletteColor,
    coverageByte: Int,
  ) {
    if (coverageByte <= 0) return
    val absVec = absorptionFixed[color.ordinal]
    // Soft wet re-wetting / lifting: keeps at least 84% of underlying pigment at max coverage
    val keepScale = 256 - ((coverageByte * 40) ushr 8)
    for (b in 0 until BAND_COUNT) {
      val prev = dest[offset + b].toInt() and 0xFF
      val lifted = (prev * keepScale) ushr 8
      val added = (absVec[b] * coverageByte) ushr 8
      // Gentle asymptotic compression near saturation to preserve hue clarity under heavy layering
      val raw = lifted + added
      val compressed = if (raw <= 210) raw else 210 + ((raw - 210) * 45) / (raw - 165)
      dest[offset + b] = min(255, compressed).toByte()
    }
  }

  /**
   * Converts a 6-band spectral optical density slice (stored as bytes `0..255`) into a
   * premultiplied/straight ARGB_8888 pixel representing transparent pigment resting on
   * paper of tone ([paperR], [paperG], [paperB] in `0..255`).
   *
   * If all 6 densities are 0, returns `0` (completely transparent).
   */
  fun densityToArgb(
    d0: Int,
    d1: Int,
    d2: Int,
    d3: Int,
    d4: Int,
    d5: Int,
    paperR: Float = 0.992f,
    paperG: Float = 0.980f,
    paperB: Float = 0.953f,
  ): Int {
    val maxD = max(max(d0, d1), max(max(d2, d3), max(d4, d5)))
    if (maxD == 0) return 0

    val t0 = transmittanceLut[d0.coerceIn(0, 255)]
    val t1 = transmittanceLut[d1.coerceIn(0, 255)]
    val t2 = transmittanceLut[d2.coerceIn(0, 255)]
    val t3 = transmittanceLut[d3.coerceIn(0, 255)]
    val t4 = transmittanceLut[d4.coerceIn(0, 255)]
    val t5 = transmittanceLut[d5.coerceIn(0, 255)]

    val linR = (R_WEIGHTS[0] * t0 + R_WEIGHTS[3] * t3 + R_WEIGHTS[4] * t4 + R_WEIGHTS[5] * t5) * paperR
    val linG = (G_WEIGHTS[1] * t1 + G_WEIGHTS[2] * t2 + G_WEIGHTS[3] * t3 + G_WEIGHTS[4] * t4) * paperG
    val linB = (B_WEIGHTS[0] * t0 + B_WEIGHTS[1] * t1 + B_WEIGHTS[2] * t2) * paperB

    // Subtle paper subsurface chroma boost so transparent watercolor washes glow brightly
    val lum = 0.2126f * linR + 0.7152f * linG + 0.0722f * linB
    val chromaBoost = 1.18f
    val outR = (lum + (linR - lum) * chromaBoost).coerceIn(0f, 1f)
    val outG = (lum + (linG - lum) * chromaBoost).coerceIn(0f, 1f)
    val outB = (lum + (linB - lum) * chromaBoost).coerceIn(0f, 1f)

    val sr = linearToSrgbLut[(outR * SRGB_LUT_SIZE).roundToInt()]
    val sg = linearToSrgbLut[(outG * SRGB_LUT_SIZE).roundToInt()]
    val sb = linearToSrgbLut[(outB * SRGB_LUT_SIZE).roundToInt()]

    // Alpha fades smoothly to 0 when optical density approaches 0 so paper fibers stay crisp
    val alpha = min(255, (maxD * 9).coerceAtMost(255))
    return (alpha shl 24) or (sr shl 16) or (sg shl 8) or sb
  }

  /**
   * Computes a live preview ARGB pixel combining an already-committed pixel density buffer
   * with an active stroke glaze of [activeColor] at [activeCoverageByte] (`0..255`) without
   * mutating [committed].
   */
  fun previewGlazeToArgb(
    committed: ByteArray,
    offset: Int,
    activeColor: PaletteColor,
    activeCoverageByte: Int,
    paperFactor: Float = 1f,
  ): Int {
    val absVec = absorptionFixed[activeColor.ordinal]
    val keepScale = 256 - ((activeCoverageByte * 40) ushr 8)

    fun blendBand(b: Int): Int {
      val prev = committed[offset + b].toInt() and 0xFF
      if (activeCoverageByte <= 0) return prev
      val lifted = (prev * keepScale) ushr 8
      val added = (absVec[b] * activeCoverageByte) ushr 8
      val raw = lifted + added
      val compressed = if (raw <= 210) raw else 210 + ((raw - 210) * 45) / (raw - 165)
      return min(255, compressed)
    }

    return densityToArgb(
      d0 = blendBand(0),
      d1 = blendBand(1),
      d2 = blendBand(2),
      d3 = blendBand(3),
      d4 = blendBand(4),
      d5 = blendBand(5),
      paperR = 0.992f * paperFactor,
      paperG = 0.980f * paperFactor,
      paperB = 0.953f * paperFactor,
    )
  }

  /**
   * Pure helper for testing and preview rendering: layers a sequence of `(color, coverage 0..1)`
   * watercolor strokes on white cotton paper and returns the resulting opaque ARGB color.
   */
  fun mixGlazes(vararg layers: Pair<PaletteColor, Float>): Int {
    val buf = ByteArray(BAND_COUNT)
    for ((color, coverage) in layers) {
      val covByte = (coverage.coerceIn(0f, 1.5f) * 255f).roundToInt().coerceIn(0, 255)
      glazeIntoBuffer(buf, 0, color, covByte)
    }
    val argb = densityToArgb(
      buf[0].toInt() and 0xFF,
      buf[1].toInt() and 0xFF,
      buf[2].toInt() and 0xFF,
      buf[3].toInt() and 0xFF,
      buf[4].toInt() and 0xFF,
      buf[5].toInt() and 0xFF,
    )
    return if (argb == 0) 0xFFFFFAF3.toInt() else (0xFF shl 24) or (argb and 0x00FFFFFF)
  }
}
