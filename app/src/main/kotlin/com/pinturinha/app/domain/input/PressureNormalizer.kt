package com.pinturinha.app.domain.input

import com.pinturinha.app.domain.model.NormalizedStrokePoint
import com.pinturinha.app.domain.model.RawTouchSample
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot

/**
 * Multi-modal per-pointer touch pressure and kinematics normalizer.
 *
 * Many capacitive Android screens report a constant `MotionEvent.getPressure()` (often `1.0f`).
 * To deliver rich, expressive pressure-sensitive painting across *every* phone, tablet, and stylus
 * (including Samsung Galaxy Tab S-Pen and toddler fingertips):
 * 1. When hardware pressure varies dynamically (or input is a stylus), hardware pressure leads.
 * 2. On fixed-pressure capacitive displays, contact patch flattening (`touchMajor` / `size`)
 *    and inverse drawing speed (slow firm press vs quick light flick) synthesize smooth pressure.
 * 3. Tracks instantaneous angle per pointer to detect sharp scribble direction reversals
 *    (used to trigger the characteristic Samsung-tablet crayon turn accent).
 */
class PressureNormalizer(
  private val density: Float = 2.5f,
) {

  private data class PointerState(
    var lastX: Float,
    var lastY: Float,
    var lastTimeNanos: Long,
    var firstRawPressure: Float,
    var hasDynamicPressure: Boolean,
    var baselineTouchMajorPx: Float,
    var smoothedPressure: Float,
    var smoothedVelocity: Float,
    var lastDirectionRad: Float,
    var hasValidDirection: Boolean,
    var distSinceReversalPx: Float,
  )

  private val pointers = HashMap<Int, PointerState>(12)

  fun onPointerDown(sample: RawTouchSample): NormalizedStrokePoint {
    val initialPressure = when {
      sample.isStylus -> sample.rawPressure.coerceIn(0.08f, 1f)
      sample.rawPressure in 0.05f..0.95f -> sample.rawPressure.coerceIn(0.18f, 1f)
      else -> estimateFromContact(sample.touchMajorPx, sample.contactSize)
    }

    val state = PointerState(
      lastX = sample.x,
      lastY = sample.y,
      lastTimeNanos = sample.timestampNanos,
      firstRawPressure = sample.rawPressure,
      hasDynamicPressure = sample.isStylus || sample.rawPressure in 0.05f..0.95f,
      baselineTouchMajorPx = sample.touchMajorPx.coerceAtLeast(8f * density),
      smoothedPressure = initialPressure,
      smoothedVelocity = 0f,
      lastDirectionRad = 0f,
      hasValidDirection = false,
      distSinceReversalPx = 0f,
    )
    pointers[sample.pointerId] = state

    return NormalizedStrokePoint(
      pointerId = sample.pointerId,
      x = sample.x,
      y = sample.y,
      pressure = initialPressure,
      velocityPxPerSec = 0f,
      directionRad = 0f,
      distanceFromPrevPx = 0f,
      isDirectionReversal = false,
      isInitialTouch = true,
      timestampNanos = sample.timestampNanos,
    )
  }

  fun onPointerMove(sample: RawTouchSample): NormalizedStrokePoint {
    val state = pointers[sample.pointerId] ?: return onPointerDown(sample)

    val dx = sample.x - state.lastX
    val dy = sample.y - state.lastY
    val distPx = hypot(dx, dy)
    val dtSec = ((sample.timestampNanos - state.lastTimeNanos).coerceAtLeast(1_000_000L)) / 1_000_000_000f

    val rawVelocity = if (distPx > 0.05f) (distPx / dtSec).coerceAtMost(8000f * density) else 0f
    state.smoothedVelocity = state.smoothedVelocity * 0.65f + rawVelocity * 0.35f

    // Detect if the digitizer provides real varying hardware pressure
    if (!state.hasDynamicPressure && abs(sample.rawPressure - state.firstRawPressure) > 0.03f) {
      state.hasDynamicPressure = true
    }

    // Track resting finger width gently downward if a lighter touch occurs
    if (sample.touchMajorPx > 2f && sample.touchMajorPx < state.baselineTouchMajorPx) {
      state.baselineTouchMajorPx = state.baselineTouchMajorPx * 0.9f + sample.touchMajorPx * 0.1f
    }

    val contactPressure = estimateFromContact(
      touchMajorPx = sample.touchMajorPx,
      contactSize = sample.contactSize,
      baselineMajorPx = state.baselineTouchMajorPx,
    )
    // Slow deliberate movement feels heavier/fuller; fast whisk feels lighter
    val speedDpPerSec = state.smoothedVelocity / density.coerceAtLeast(1f)
    val velocityPressure = (1f - (speedDpPerSec / 1400f).coerceIn(0f, 0.72f)).coerceIn(0.25f, 0.92f)

    val targetPressure = when {
      sample.isStylus -> sample.rawPressure.coerceIn(0.06f, 1f)
      state.hasDynamicPressure -> {
        val hw = sample.rawPressure.coerceIn(0.08f, 1f)
        (hw * 0.78f + contactPressure * 0.14f + velocityPressure * 0.08f).coerceIn(0.10f, 1f)
      }
      sample.touchMajorPx > 4f || sample.contactSize > 0.01f -> {
        (contactPressure * 0.62f + velocityPressure * 0.38f).coerceIn(0.14f, 1f)
      }
      else -> velocityPressure
    }

    // Smooth pressure transitions to eliminate jitter in stroke width and audio gain
    state.smoothedPressure = state.smoothedPressure * 0.68f + targetPressure * 0.32f

    // Direction & scribble reversal tracking (requires meaningful travel to ignore sensor noise)
    var directionRad = state.lastDirectionRad
    var isReversal = false
    val minTurnSegmentPx = 3.5f * density
    state.distSinceReversalPx += distPx
    if (distPx >= minTurnSegmentPx) {
      val newAngle = atan2(dy, dx)
      if (state.hasValidDirection) {
        val alignment = cos(newAngle - state.lastDirectionRad)
        if (alignment < -0.25f && state.distSinceReversalPx > 14f * density) {
          isReversal = true
          state.distSinceReversalPx = 0f
        }
      }
      directionRad = newAngle
      state.lastDirectionRad = newAngle
      state.hasValidDirection = true
    }

    state.lastX = sample.x
    state.lastY = sample.y
    state.lastTimeNanos = sample.timestampNanos

    return NormalizedStrokePoint(
      pointerId = sample.pointerId,
      x = sample.x,
      y = sample.y,
      pressure = state.smoothedPressure,
      velocityPxPerSec = state.smoothedVelocity,
      directionRad = directionRad,
      distanceFromPrevPx = distPx,
      isDirectionReversal = isReversal,
      isInitialTouch = false,
      timestampNanos = sample.timestampNanos,
    )
  }

  fun onPointerUp(pointerId: Int) {
    pointers.remove(pointerId)
  }

  fun clear() {
    pointers.clear()
  }

  val activeCount: Int get() = pointers.size

  private fun estimateFromContact(
    touchMajorPx: Float,
    contactSize: Float,
    baselineMajorPx: Float = 14f * density,
  ): Float {
    if (touchMajorPx > 2f) {
      val majorDp = touchMajorPx / density.coerceAtLeast(1f)
      val absolute = ((majorDp - 6f) / 30f).coerceIn(0.18f, 1f)
      val relative = ((touchMajorPx / baselineMajorPx.coerceAtLeast(1f)) - 0.55f).coerceIn(0.18f, 1f)
      return (absolute * 0.55f + relative * 0.45f).coerceIn(0.18f, 1f)
    }
    if (contactSize > 0.005f) {
      return ((contactSize - 0.02f) / 0.22f).coerceIn(0.20f, 1f)
    }
    return 0.52f
  }
}
