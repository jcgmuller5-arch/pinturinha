package com.pinturinha.app.domain.color

import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.max
import kotlin.math.min

class PigmentMixerTest {

  @Test
  fun paletteHasExactEightColorsAndFourBrushes() {
    assertEquals(8, PaletteColor.entries.size)
    assertEquals(
      listOf(
        PaletteColor.RED,
        PaletteColor.ORANGE,
        PaletteColor.YELLOW,
        PaletteColor.GREEN,
        PaletteColor.BLUE,
        PaletteColor.INDIGO,
        PaletteColor.VIOLET,
        PaletteColor.BLACK,
      ),
      PaletteColor.entries,
    )
    assertEquals(4, BrushType.entries.size)
  }

  @Test
  fun emptyDensityIsFullyTransparent() {
    assertEquals(0, PigmentMixer.densityToArgb(0, 0, 0, 0, 0, 0))
  }

  @Test
  fun yellowOverBlueMixesIntoVibrantGreenNotMuddyGray() {
    val mixed = PigmentMixer.mixGlazes(
      PaletteColor.BLUE to 0.72f,
      PaletteColor.YELLOW to 0.78f,
    )
    val (r, g, b) = unpackRgb(mixed)
    val (hue, sat, _) = rgbToHsv(r, g, b)

    assertTrue("Expected green channel ($g) to exceed red ($r) and blue ($b)", g > r + 25 && g > b + 20)
    assertTrue("Expected green hue in [85, 165], got $hue (rgb=$r,$g,$b)", hue in 85f..165f)
    assertTrue("Expected vivid green saturation > 0.30, got $sat", sat > 0.30f)
  }

  @Test
  fun blueOverYellowAlsoMixesIntoVibrantGreen() {
    val mixed = PigmentMixer.mixGlazes(
      PaletteColor.YELLOW to 0.78f,
      PaletteColor.BLUE to 0.72f,
    )
    val (r, g, b) = unpackRgb(mixed)
    val (hue, sat, _) = rgbToHsv(r, g, b)

    assertTrue("Expected green channel dominant (rgb=$r,$g,$b)", g > r + 20 && g > b + 12)
    assertTrue("Expected green hue in [85, 170], got $hue", hue in 85f..170f)
    assertTrue("Expected non-muddy saturation > 0.28, got $sat", sat > 0.28f)
  }

  @Test
  fun redAndYellowMixIntoWarmOrange() {
    val mixed = PigmentMixer.mixGlazes(
      PaletteColor.RED to 0.65f,
      PaletteColor.YELLOW to 0.75f,
    )
    val (r, g, b) = unpackRgb(mixed)
    val (hue, sat, _) = rgbToHsv(r, g, b)

    assertTrue("Expected R > G > B for orange (rgb=$r,$g,$b)", r > g && g > b)
    assertTrue("Expected orange hue in [12, 52], got $hue (rgb=$r,$g,$b)", hue in 12f..52f)
    assertTrue("Expected vibrant orange saturation > 0.45, got $sat", sat > 0.45f)
  }

  @Test
  fun redAndBlueMixIntoPurpleViolet() {
    val mixed = PigmentMixer.mixGlazes(
      PaletteColor.RED to 0.68f,
      PaletteColor.BLUE to 0.68f,
    )
    val (r, g, b) = unpackRgb(mixed)
    val (hue, sat, _) = rgbToHsv(r, g, b)

    assertTrue("Expected green ($g) to be lowest for purple (rgb=$r,$g,$b)", g < r && g < b)
    assertTrue("Expected violet/purple hue in [235, 325], got $hue (rgb=$r,$g,$b)", hue in 235f..325f)
    assertTrue("Expected noticeable purple saturation > 0.20, got $sat", sat > 0.20f)
  }

  @Test
  fun layeringSameColorDeepensLuminanceSmoothly() {
    val onePass = PigmentMixer.mixGlazes(PaletteColor.RED to 0.5f)
    val twoPasses = PigmentMixer.mixGlazes(PaletteColor.RED to 0.5f, PaletteColor.RED to 0.5f)
    val lum1 = luminance(onePass)
    val lum2 = luminance(twoPasses)
    assertTrue("Second glaze ($lum2) should be deeper than single wash ($lum1)", lum2 < lum1 - 8f)
    assertTrue("Double glaze should remain luminous rather than pure black ($lum2)", lum2 > 35f)
  }

  private fun unpackRgb(argb: Int): Triple<Int, Int, Int> =
    Triple((argb ushr 16) and 0xFF, (argb ushr 8) and 0xFF, argb and 0xFF)

  private fun luminance(argb: Int): Float {
    val (r, g, b) = unpackRgb(argb)
    return 0.2126f * r + 0.7152f * g + 0.0722f * b
  }

  private fun rgbToHsv(r: Int, g: Int, b: Int): Triple<Float, Float, Float> {
    val rf = r / 255f
    val gf = g / 255f
    val bf = b / 255f
    val maxC = max(rf, max(gf, bf))
    val minC = min(rf, min(gf, bf))
    val delta = maxC - minC
    val hue = when {
      delta < 1e-5f -> 0f
      maxC == rf -> 60f * (((gf - bf) / delta) % 6f)
      maxC == gf -> 60f * (((bf - rf) / delta) + 2f)
      else -> 60f * (((rf - gf) / delta) + 4f)
    }.let { if (it < 0f) it + 360f else it }
    val sat = if (maxC < 1e-5f) 0f else delta / maxC
    return Triple(hue, sat, maxC)
  }
}
