package com.pinturinha.app.domain.input

import com.pinturinha.app.domain.model.RawTouchSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PressureNormalizerTest {

  @Test
  fun tracksMultipleSimultaneousFingersIndependently() {
    val normalizer = PressureNormalizer(density = 2f)
    val t0 = 1_000_000_000L

    for (id in 0 until 5) {
      val pt = normalizer.onPointerDown(
        RawTouchSample(
          pointerId = id,
          x = id * 120f,
          y = 200f,
          rawPressure = 0.2f + id * 0.15f,
          contactSize = 0.1f,
          touchMajorPx = 28f,
          timestampNanos = t0,
        ),
      )
      assertEquals(id, pt.pointerId)
      assertTrue(pt.isInitialTouch)
    }
    assertEquals(5, normalizer.activeCount)

    normalizer.onPointerUp(2)
    assertEquals(4, normalizer.activeCount)

    normalizer.clear()
    assertEquals(0, normalizer.activeCount)
  }

  @Test
  fun hardwareStylusPressureScalesOutputDirectly() {
    val normalizer = PressureNormalizer(density = 2f)
    val t0 = 1_000_000_000L
    val light = normalizer.onPointerDown(
      RawTouchSample(0, 10f, 10f, rawPressure = 0.15f, contactSize = 0f, touchMajorPx = 0f, timestampNanos = t0, isStylus = true),
    )
    var heavy = light
    for (step in 1..12) {
      heavy = normalizer.onPointerMove(
        RawTouchSample(0, 10f + step * 5f, 10f, rawPressure = 0.95f, contactSize = 0f, touchMajorPx = 0f, timestampNanos = t0 + step * 8_000_000L, isStylus = true),
      )
    }
    assertTrue("Heavy stylus press (${heavy.pressure}) must exceed light (${light.pressure})", heavy.pressure > light.pressure + 0.55f)
  }

  @Test
  fun fixedPressureCapacitiveScreenRespondsToFingerContactArea() {
    val normalizer = PressureNormalizer(density = 2f)
    val t0 = 1_000_000_000L

    val light = normalizer.onPointerDown(
      RawTouchSample(1, 50f, 50f, rawPressure = 1f, contactSize = 0.04f, touchMajorPx = 16f, timestampNanos = t0),
    )
    var flatFinger = light
    for (step in 1..10) {
      flatFinger = normalizer.onPointerMove(
        RawTouchSample(1, 50f + step * 4f, 50f, rawPressure = 1f, contactSize = 0.22f, touchMajorPx = 68f, timestampNanos = t0 + step * 16_000_000L),
      )
    }
    assertTrue(
      "Flatter finger contact (${flatFinger.pressure}) should raise inferred pressure over light tip (${light.pressure})",
      flatFinger.pressure > light.pressure + 0.25f,
    )
  }

  @Test
  fun detectsSharpBackAndForthScribbleDirectionReversal() {
    val normalizer = PressureNormalizer(density = 2f)
    val t0 = 1_000_000_000L
    normalizer.onPointerDown(RawTouchSample(0, 100f, 100f, 0.5f, 0.1f, 30f, t0))

    // Sweep cleanly to the right (> 14dp = 28px)
    val m1 = normalizer.onPointerMove(RawTouchSample(0, 130f, 100f, 0.5f, 0.1f, 30f, t0 + 16_000_000L))
    val m2 = normalizer.onPointerMove(RawTouchSample(0, 165f, 100f, 0.5f, 0.1f, 30f, t0 + 32_000_000L))
    assertFalse(m1.isDirectionReversal)
    assertFalse(m2.isDirectionReversal)

    // Reverse sharply to the left (classic crayon back-and-forth scribble!)
    val reversal = normalizer.onPointerMove(RawTouchSample(0, 145f, 102f, 0.5f, 0.1f, 30f, t0 + 48_000_000L))
    assertTrue("Expected direction reversal to be flagged", reversal.isDirectionReversal)
  }
}
