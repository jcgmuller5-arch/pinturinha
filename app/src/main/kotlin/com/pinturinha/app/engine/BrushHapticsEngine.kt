package com.pinturinha.app.engine

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.pinturinha.app.domain.model.BrushType
import kotlin.math.roundToInt

/**
 * Tactile haptic feedback engine tuned distinctly for each of the 4 physical brushes.
 *
 * Uses modern Android `VibrationEffect.Composition` hardware primitives (API 30/31+)
 * when available, with smooth amplitude-controlled `createOneShot` / `createWaveform`
 * fallbacks for older devices and tablets with linear resonant actuators (LRA).
 *
 * Travel-distance driven so vibrations feel like rubbing real physical media on paper
 * (never buzzing while a finger is resting still!).
 */
class BrushHapticsEngine(context: Context) {

  private val vibrator: Vibrator? = resolveVibrator(context)
  private val hasAmplitudeControl: Boolean = vibrator?.hasAmplitudeControl() == true

  private val supportsLowTick: Boolean
  private val supportsTick: Boolean
  private val supportsThud: Boolean
  private val supportsQuickRise: Boolean

  private var accumulatedDistDp: Float = 0f
  private var lastPulseElapsedMs: Long = 0L
  private var rngState: Int = 0x4F1BBCDC

  var isEnabled: Boolean = true

  init {
    if (vibrator != null && vibrator.hasVibrator() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      supportsLowTick = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_LOW_TICK)
      supportsTick = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_TICK)
      supportsThud = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
        vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_THUD)
      supportsQuickRise = vibrator.areAllPrimitivesSupported(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE)
    } else {
      supportsLowTick = false
      supportsTick = false
      supportsThud = false
      supportsQuickRise = false
    }
  }

  /** Soft distinct touch-down texture when a finger first lands on the drawing paper. */
  fun onBrushTouchDown(brush: BrushType, pressure: Float) {
    if (!canVibrate()) return
    val p = pressure.coerceIn(0.15f, 1f)
    accumulatedDistDp = 0f

    when (brush) {
      BrushType.GOUACHE -> {
        // Plush, thick cushioned dab of creamy paint
        if (supportsThud && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.28f + p * 0.34f)
        } else {
          vibrateOneShot(durationMs = 16L, amplitude = (46 + p * 64).roundToInt())
        }
      }
      BrushType.WATERCOLOR -> {
        // Feather-light wet brush kiss
        if (supportsQuickRise && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.16f + p * 0.18f)
        } else {
          vibrateOneShot(durationMs = 10L, amplitude = (22 + p * 32).roundToInt())
        }
      }
      BrushType.SAND -> {
        // Quick twin sparkle of landing grains
        if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          val effect = VibrationEffect.startComposition()
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.25f + p * 0.25f, 0)
            .addPrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.18f + p * 0.20f, 14)
            .compose()
          safeVibrate(effect)
        } else {
          vibrateOneShot(durationMs = 9L, amplitude = (36 + p * 44).roundToInt())
        }
      }
      BrushType.CRAYON -> {
        // Dry waxy tip grip touching heavy drawing paper
        if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, 0.30f + p * 0.35f)
        } else {
          vibrateOneShot(durationMs = 11L, amplitude = (42 + p * 54).roundToInt())
        }
      }
    }
    lastPulseElapsedMs = SystemClock.elapsedRealtime()
  }

  /**
   * Emits realistic brush-specific micro-haptics synchronized to real travel distance in `dp`.
   */
  fun onBrushMove(
    brush: BrushType,
    deltaDistDp: Float,
    pressure: Float,
    isDirectionReversal: Boolean,
  ) {
    if (!canVibrate() || deltaDistDp <= 0.1f) return
    val p = pressure.coerceIn(0.1f, 1f)
    val now = SystemClock.elapsedRealtime()

    // Signature snappy wax re-grip bump when reversing a crayon scribble back-and-forth!
    if (brush == BrushType.CRAYON && isDirectionReversal && now - lastPulseElapsedMs >= 26L) {
      if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, (0.38f + p * 0.42f).coerceAtMost(0.85f))
      } else {
        vibrateOneShot(durationMs = 12L, amplitude = (55 + p * 75).roundToInt())
      }
      accumulatedDistDp = 0f
      lastPulseElapsedMs = now
      return
    }

    accumulatedDistDp += deltaDistDp

    val jitterFactor = when (brush) {
      BrushType.SAND -> 0.58f + nextFloat01() * 0.85f // Organic irregular mineral grit spacing
      BrushType.CRAYON -> 0.85f + nextFloat01() * 0.32f // Steady bumpy paper tooth
      BrushType.GOUACHE -> 0.92f + nextFloat01() * 0.16f
      BrushType.WATERCOLOR -> 0.90f + nextFloat01() * 0.22f
    }
    val thresholdDp = brush.hapticStepDp * jitterFactor
    if (accumulatedDistDp < thresholdDp) return

    val minIntervalMs = when (brush) {
      BrushType.SAND -> 22L
      BrushType.CRAYON -> 28L
      BrushType.GOUACHE -> 56L
      BrushType.WATERCOLOR -> 82L
    }
    if (now - lastPulseElapsedMs < minIntervalMs) return

    accumulatedDistDp = 0f
    lastPulseElapsedMs = now

    when (brush) {
      BrushType.CRAYON -> {
        // Bumpy rhythmic wax-on-cold-press-tooth resistance scaled by finger pressure
        val scale = (0.16f + p * 0.52f).coerceIn(0.14f, 0.72f)
        if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
        } else {
          vibrateOneShot(durationMs = 9L, amplitude = (28 + p * 78).roundToInt())
        }
      }
      BrushType.SAND -> {
        // Crisp, sparkling stochastic micro-grit ticks simulating grains rolling under fingertip
        val grit = 0.7f + nextFloat01() * 0.55f
        val scale = ((0.14f + p * 0.36f) * grit).coerceIn(0.12f, 0.58f)
        if (supportsTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, scale * 0.75f)
        } else if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
        } else {
          vibrateOneShot(durationMs = 6L, amplitude = (24 + p * 56 * grit).roundToInt())
        }
      }
      BrushType.GOUACHE -> {
        // Soft, velvety, thick cushioned glide through dense tempera paint
        val scale = (0.18f + p * 0.36f).coerceIn(0.16f, 0.56f)
        if (supportsThud && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, scale)
        } else if (hasAmplitudeControl) {
          val amp = (28 + p * 46).roundToInt().coerceIn(1, 255)
          val wave = VibrationEffect.createWaveform(
            longArrayOf(0L, 12L, 12L),
            intArrayOf(0, amp, (amp * 0.45f).roundToInt().coerceAtLeast(1)),
            -1,
          )
          safeVibrate(wave)
        } else {
          vibrateOneShot(durationMs = 14L, amplitude = 42)
        }
      }
      BrushType.WATERCOLOR -> {
        // Ultra-subtle slippery liquid shimmer (never harsh or scratchy)
        val scale = (0.10f + p * 0.16f).coerceIn(0.08f, 0.28f)
        if (supportsQuickRise && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
          vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, scale)
        } else {
          vibrateOneShot(durationMs = 8L, amplitude = (16 + p * 22).roundToInt())
        }
      }
    }
  }

  fun onPointerAllUp() {
    accumulatedDistDp = 0f
  }

  /** Playful bubble pop click when selecting a rainbow color. */
  fun onColorPicked() {
    if (!canVibrate()) return
    if (supportsTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.48f)
    } else {
      vibrateOneShot(durationMs = 14L, amplitude = 85)
    }
  }

  /** Signature tactile confirmation matching the newly chosen brush. */
  fun onBrushPicked(brush: BrushType) {
    if (!canVibrate()) return
    onBrushTouchDown(brush, pressure = 0.72f)
  }

  fun onHoldClearTick(progress: Float) {
    if (!canVibrate()) return
    val scale = (0.20f + progress.coerceIn(0f, 1f) * 0.55f)
    if (supportsLowTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      vibratePrimitive(VibrationEffect.Composition.PRIMITIVE_LOW_TICK, scale)
    } else {
      vibrateOneShot(durationMs = 10L, amplitude = (40 + progress * 90).roundToInt())
    }
  }

  fun onCelebrationPulse() {
    if (!canVibrate()) return
    if (supportsTick && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val effect = VibrationEffect.startComposition()
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.45f, 0)
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.65f, 65)
        .addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.88f, 65)
        .compose()
      safeVibrate(effect)
    } else {
      vibrateOneShot(durationMs = 28L, amplitude = 130)
    }
  }

  private fun canVibrate(): Boolean = isEnabled && vibrator?.hasVibrator() == true

  private fun vibratePrimitive(primitiveId: Int, scale: Float) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      val effect = VibrationEffect.startComposition()
        .addPrimitive(primitiveId, scale.coerceIn(0.05f, 1f))
        .compose()
      safeVibrate(effect)
    }
  }

  private fun vibrateOneShot(durationMs: Long, amplitude: Int) {
    val amp = if (hasAmplitudeControl) {
      amplitude.coerceIn(1, 255)
    } else {
      VibrationEffect.DEFAULT_AMPLITUDE
    }
    safeVibrate(VibrationEffect.createOneShot(durationMs.coerceAtLeast(4L), amp))
  }

  private fun safeVibrate(effect: VibrationEffect) {
    try {
      vibrator?.vibrate(effect)
    } catch (_: Throwable) {
      // Never crash drawing loop on vendor vibrator quirks
    }
  }

  private fun nextFloat01(): Float {
    var x = rngState
    x = x xor (x shl 13)
    x = x xor (x ushr 17)
    x = x xor (x shl 5)
    rngState = x
    return ((x ushr 8) and 0xFFFFFF) / 16777215f
  }

  private fun resolveVibrator(context: Context): Vibrator? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      val vm = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
      vm?.defaultVibrator
    } else {
      @Suppress("DEPRECATION")
      context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }
  }
}
