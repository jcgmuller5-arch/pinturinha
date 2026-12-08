package com.pinturinha.app.domain.audio

import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.MotionAcousticSnapshot
import com.pinturinha.app.domain.model.PaletteColor
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Pure-Kotlin real-time procedural DSP audio synthesizer for **Pinturinha**.
 *
 * Generates organic, velocity- and pressure-reactive foley sounds for all 4 brushes
 * plus cheerful toddler-friendly marimba/bubble UI sounds — zero audio loops, zero clicks,
 * and gentle high-frequency rolloff tailored for young ears.
 *
 * Brush acoustic models:
 * - **CRAYON (Samsung tablet-style)**: Signature cozy dry wax-on-drawing-paper ASMR scratch —
 *   warm desk-backed paper body (460-820 Hz) + spatial paper-ridge modulated tooth grit
 *   (1,950-3,550 Hz) + sparse stick-slip wax micro-chirps (1,250-2,050 Hz) + expressive
 *   back-and-forth scribble direction-reversal friction accents.
 * - **GOUACHE**: Thick, creamy, damp bristle sweep (220-580 Hz) + damped viscous paint smear
 *   formant (780-1,300 Hz) + soft rounded wet dab transient on landing.
 * - **WATERCOLOR**: Calm airy wet-hair wash glide (340-1,250 Hz) + subtle Minnaert-style
 *   upward-chirping liquid micro-droplet shimmers.
 * - **SAND**: Crisp high-density stochastic Poisson mineral grain impulses through dual quartz
 *   resonators (1,250-2,050 Hz & 3,200-5,900 Hz) with a soft ~220 ms tumbling-grain tail.
 */
class BrushSoundSynth(
  val sampleRate: Int = 48_000,
) {

  sealed interface UiSound {
    data class ColorNote(val color: PaletteColor) : UiSound
    data class BrushPreview(val brush: BrushType) : UiSound
    data object UndoSwoosh : UiSound
    data object ClearSparkle : UiSound
    data object SaveFanfare : UiSound
    data class HoldTick(val progress: Float) : UiSound
  }

  /** Lightweight second-order RBJ biquad filter (zero allocations per block). */
  private class Biquad {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private var z1 = 0f
    private var z2 = 0f

    fun configureBandPass(freqHz: Float, q: Float, sampleRate: Int) {
      val clampedF = freqHz.coerceIn(40f, sampleRate * 0.44f)
      val clampedQ = q.coerceAtLeast(0.3f)
      val w0 = (2.0 * PI * clampedF / sampleRate).toFloat()
      val alpha = sin(w0) / (2f * clampedQ)
      val cosW0 = cos(w0)
      val a0 = 1f + alpha
      b0 = alpha / a0
      b1 = 0f
      b2 = -alpha / a0
      a1 = (-2f * cosW0) / a0
      a2 = (1f - alpha) / a0
    }

    fun configureLowPass(freqHz: Float, q: Float, sampleRate: Int) {
      val clampedF = freqHz.coerceIn(60f, sampleRate * 0.45f)
      val clampedQ = q.coerceAtLeast(0.35f)
      val w0 = (2.0 * PI * clampedF / sampleRate).toFloat()
      val alpha = sin(w0) / (2f * clampedQ)
      val cosW0 = cos(w0)
      val a0 = 1f + alpha
      val oneMinusCos = 1f - cosW0
      b0 = (oneMinusCos * 0.5f) / a0
      b1 = oneMinusCos / a0
      b2 = (oneMinusCos * 0.5f) / a0
      a1 = (-2f * cosW0) / a0
      a2 = (1f - alpha) / a0
    }

    fun process(x: Float): Float {
      val y = b0 * x + z1
      z1 = b1 * x - a1 * y + z2
      z2 = b2 * x - a2 * y
      // Prevent denormals on mobile ARM CPUs
      if (z1 > -1e-20f && z1 < 1e-20f) z1 = 0f
      if (z2 > -1e-20f && z2 < 1e-20f) z2 = 0f
      return y
    }

    fun reset() {
      z1 = 0f
      z2 = 0f
    }
  }

  /** One-shot melodic / water-droplet / transient synth voice. */
  private class ToneVoice {
    var active = false
    var phase = 0f
    var freqStart = 440f
    var freqEnd = 440f
    var amp = 0f
    var elapsedSec = 0f
    var delaySec = 0f
    var durationSec = 0.1f
    var harmonicMix = 0.18f

    fun trigger(
      freqStart: Float,
      freqEnd: Float = freqStart,
      amp: Float,
      durationSec: Float,
      delaySec: Float = 0f,
      harmonicMix: Float = 0.18f,
    ) {
      this.active = true
      this.phase = 0f
      this.freqStart = freqStart
      this.freqEnd = freqEnd
      this.amp = amp
      this.elapsedSec = 0f
      this.delaySec = delaySec
      this.durationSec = durationSec.coerceAtLeast(0.008f)
      this.harmonicMix = harmonicMix
    }

    fun sample(dt: Float): Float {
      if (!active) return 0f
      if (delaySec > 0f) {
        delaySec -= dt
        return 0f
      }
      elapsedSec += dt
      val t = elapsedSec / durationSec
      if (t >= 1f) {
        active = false
        return 0f
      }
      val attack = (elapsedSec / 0.004f).coerceAtMost(1f)
      val decay = exp(-t * 5.2f)
      val freq = freqStart + (freqEnd - freqStart) * t
      phase += TWO_PI * freq * dt
      if (phase > TWO_PI) phase -= TWO_PI
      val fundamental = sin(phase)
      val overtone = sin(phase * 2f) * harmonicMix * (1f - t)
      return (fundamental + overtone) * amp * attack * decay
    }
  }

  companion object {
    private const val TWO_PI = (PI * 2.0).toFloat()

    // Ascending joyful C-major rainbow scale + warm low bass C4 for Black
    private val COLOR_FREQS_HZ = floatArrayOf(
      523.25f, // RED    - C5
      587.33f, // ORANGE - D5
      659.25f, // YELLOW - E5
      698.46f, // GREEN  - F5
      783.99f, // BLUE   - G5
      880.00f, // INDIGO - A5
      987.77f, // VIOLET - B5
      329.63f, // BLACK  - E4 warm wood block
    )
  }

  private val dt: Float = 1f / sampleRate.coerceAtLeast(8_000)

  // Fast Paul Kellet pink noise state
  private var pk0 = 0f
  private var pk1 = 0f
  private var pk2 = 0f
  private var pk3 = 0f
  private var pk4 = 0f
  private var pk5 = 0f
  private var pk6 = 0f
  private var rngState = 0x6D2B79F5

  // Smoothed brush motion envelopes
  private var activeBrush: BrushType = BrushType.CRAYON
  private var targetSpeed = 0f
  private var smoothSpeed = 0f
  private var targetPressure = 0.5f
  private var smoothPressure = 0.5f
  private var targetVoiceScale = 1f
  private var smoothVoiceScale = 1f
  private var motionGain = 0f
  private var reversalEnv = 0f
  private var touchDownEnv = 0f
  private var sandTailEnv = 0f
  private var silentBlocks = 0

  // Brush preview burst (when selecting a brush icon on the dock!)
  private var previewTimerSec = 0f
  private var previewBrush = BrushType.CRAYON

  // Spatial paper-ridge oscillator phases for Samsung tablet-style crayon texture
  private var crayonToothPhase = 0f
  private var crayonSubPhase = 0f
  private var gouacheLfoPhase = 0f

  // Dedicated filter banks
  private val crayonBodyBp = Biquad()
  private val crayonToothBp = Biquad()
  private val crayonWaxBiteBp = Biquad()
  private val crayonSoftLp = Biquad()

  private val gouacheWarmBp = Biquad()
  private val gouacheViscousBp = Biquad()

  private val wcWashBp = Biquad()
  private val wcAirLp = Biquad()

  private val sandSparkleBp = Biquad()
  private val sandPebbleBp = Biquad()

  // Child-safe warm master ear-protection lowpass
  private val masterLp = Biquad()

  // Reusable polyphonic pool for water droplets + UI marimba notes
  private val voices = Array(10) { ToneVoice() }
  private var nextVoiceIdx = 0

  init {
    crayonBodyBp.configureBandPass(560f, 1.35f, sampleRate)
    crayonToothBp.configureBandPass(2450f, 1.85f, sampleRate)
    crayonWaxBiteBp.configureBandPass(1580f, 4.2f, sampleRate)
    crayonSoftLp.configureLowPass(5400f, 0.707f, sampleRate)

    gouacheWarmBp.configureBandPass(340f, 0.85f, sampleRate)
    gouacheViscousBp.configureBandPass(960f, 2.1f, sampleRate)

    wcWashBp.configureBandPass(640f, 0.72f, sampleRate)
    wcAirLp.configureLowPass(2600f, 0.707f, sampleRate)

    sandSparkleBp.configureBandPass(4300f, 1.45f, sampleRate)
    sandPebbleBp.configureBandPass(1620f, 1.35f, sampleRate)

    masterLp.configureLowPass(7600f, 0.707f, sampleRate)
  }

  /**
   * Updates continuous motion state from the latest touch event snapshot.
   * Called right before rendering a PCM block on the audio thread.
   */
  fun applyMotion(snapshot: MotionAcousticSnapshot, staleDecay: Boolean) {
    activeBrush = snapshot.brush
    if (snapshot.activePointerCount > 0 && !staleDecay) {
      targetSpeed = snapshot.speedNorm.coerceIn(0f, 1.35f)
      targetPressure = snapshot.pressureNorm.coerceIn(0.08f, 1f)
      // Gentle sqrt scaling for multi-finger harmony without blowing up volume
      targetVoiceScale = sqrt(snapshot.activePointerCount.coerceIn(1, 10).toFloat()).coerceAtMost(2.0f)

      if (snapshot.reversalAccent > 0.05f) {
        reversalEnv = maxOf(reversalEnv, snapshot.reversalAccent.coerceAtMost(1f))
      }
      if (snapshot.touchDownAccent > 0.05f) {
        val imp = snapshot.touchDownAccent.coerceAtMost(1f)
        touchDownEnv = maxOf(touchDownEnv, imp)
        when (snapshot.brush) {
          BrushType.WATERCOLOR -> spawnWaterDroplet(0.085f * imp, 820f + nextFloat01() * 380f)
          BrushType.GOUACHE -> spawnVoice(
            freqStart = 250f + imp * 40f,
            freqEnd = 155f,
            amp = 0.09f * imp,
            durationSec = 0.048f,
            harmonicMix = 0.08f,
          )
          BrushType.SAND -> sandTailEnv = maxOf(sandTailEnv, 0.45f * imp)
          BrushType.CRAYON -> spawnVoice(
            freqStart = 390f,
            freqEnd = 240f,
            amp = 0.042f * imp,
            durationSec = 0.022f,
            harmonicMix = 0.05f,
          )
        }
      }
      if (snapshot.brush == BrushType.SAND && targetSpeed > 0.04f) {
        sandTailEnv = maxOf(sandTailEnv, (targetSpeed * 0.75f + targetPressure * 0.25f).coerceIn(0.2f, 1f))
      }
      silentBlocks = 0
    } else {
      targetSpeed = 0f
      if (snapshot.activePointerCount == 0) {
        targetVoiceScale = 1f
      }
      silentBlocks++
    }
  }

  /** Triggers a cheerful musical UI sound or brief tactile brush preview snippet. */
  fun triggerUiSound(sound: UiSound) {
    when (sound) {
      is UiSound.ColorNote -> {
        val freq = COLOR_FREQS_HZ[sound.color.ordinal]
        // Warm wooden marimba note + tiny bright bubble pop harmonic
        spawnVoice(freqStart = freq, freqEnd = freq * 1.004f, amp = 0.24f, durationSec = 0.22f, harmonicMix = 0.22f)
        spawnVoice(freqStart = freq * 0.75f, freqEnd = freq * 1.5f, amp = 0.06f, durationSec = 0.035f, harmonicMix = 0f)
      }
      is UiSound.BrushPreview -> {
        previewBrush = sound.brush
        previewTimerSec = 0.145f
        when (sound.brush) {
          BrushType.CRAYON -> {
            reversalEnv = 0.85f
            spawnVoice(380f, 290f, amp = 0.04f, durationSec = 0.028f, harmonicMix = 0.04f)
          }
          BrushType.WATERCOLOR -> {
            spawnWaterDroplet(0.16f, 760f)
            spawnWaterDroplet(0.11f, 1080f, delaySec = 0.055f)
          }
          BrushType.GOUACHE -> {
            spawnVoice(280f, 170f, amp = 0.14f, durationSec = 0.065f, harmonicMix = 0.10f)
            spawnVoice(420f, 360f, amp = 0.07f, durationSec = 0.075f, delaySec = 0.025f)
          }
          BrushType.SAND -> {
            sandTailEnv = 0.9f
          }
        }
      }
      UiSound.UndoSwoosh -> {
        spawnVoice(659.25f, 523.25f, amp = 0.18f, durationSec = 0.12f, harmonicMix = 0.14f)
        spawnVoice(523.25f, 392.00f, amp = 0.15f, durationSec = 0.16f, delaySec = 0.065f, harmonicMix = 0.12f)
      }
      UiSound.ClearSparkle -> {
        spawnVoice(523.25f, 523.25f, amp = 0.15f, durationSec = 0.22f, delaySec = 0.00f)
        spawnVoice(659.25f, 659.25f, amp = 0.15f, durationSec = 0.22f, delaySec = 0.05f)
        spawnVoice(783.99f, 783.99f, amp = 0.17f, durationSec = 0.28f, delaySec = 0.10f)
      }
      UiSound.SaveFanfare -> {
        spawnVoice(523.25f, 523.25f, amp = 0.18f, durationSec = 0.18f, delaySec = 0.00f, harmonicMix = 0.25f)
        spawnVoice(659.25f, 659.25f, amp = 0.18f, durationSec = 0.18f, delaySec = 0.075f, harmonicMix = 0.25f)
        spawnVoice(783.99f, 783.99f, amp = 0.19f, durationSec = 0.20f, delaySec = 0.15f, harmonicMix = 0.25f)
        spawnVoice(1046.50f, 1046.50f, amp = 0.23f, durationSec = 0.36f, delaySec = 0.225f, harmonicMix = 0.28f)
      }
      is UiSound.HoldTick -> {
        val f = 420f + sound.progress.coerceIn(0f, 1f) * 440f
        spawnVoice(f, f * 1.03f, amp = 0.11f, durationSec = 0.055f, harmonicMix = 0.10f)
      }
    }
  }

  /**
   * Renders [frameCount] mono 16-bit PCM samples into [outPcm].
   * Retunes resonant filter coefficients once per block for CPU efficiency.
   */
  fun renderBlock(outPcm: ShortArray, frameCount: Int = outPcm.size) {
    val isPreviewing = previewTimerSec > 0f
    val brush = if (isPreviewing && targetSpeed < 0.02f) previewBrush else activeBrush

    // Update block-rate filter frequencies driven by smoothed speed & pressure
    val effSpeed = if (isPreviewing && targetSpeed < 0.02f) {
      val env = sin((previewTimerSec / 0.145f).coerceIn(0f, 1f) * PI).toFloat()
      0.58f * env
    } else {
      smoothSpeed
    }
    val effPressure = if (isPreviewing && targetSpeed < 0.02f) 0.62f else smoothPressure
    retuneBrushFilters(brush, effSpeed, effPressure)

    val speedAttack = 1f - exp(-dt / 0.016f)
    val speedRelease = 1f - exp(-dt / 0.046f)
    val gainAttack = 1f - exp(-dt / 0.014f)
    val gainRelease = 1f - exp(-dt / 0.052f)
    val reversalDecay = exp(-dt / 0.038f)
    val touchDownDecay = exp(-dt / 0.024f)
    val sandTailDecay = exp(-dt / 0.165f)

    for (i in 0 until frameCount) {
      val isPreviewSample = previewTimerSec > 0f
      if (isPreviewSample) {
        previewTimerSec = (previewTimerSec - dt).coerceAtLeast(0f)
      }

      val spAlpha = if (targetSpeed > smoothSpeed) speedAttack else speedRelease
      smoothSpeed += (targetSpeed - smoothSpeed) * spAlpha
      smoothPressure += (targetPressure - smoothPressure) * 0.004f
      smoothVoiceScale += (targetVoiceScale - smoothVoiceScale) * 0.004f

      val rawSpeed = if (isPreviewSample && smoothSpeed < 0.05f) {
        0.58f * sin((previewTimerSec / 0.145f).coerceIn(0f, 1f) * PI).toFloat()
      } else {
        smoothSpeed
      }

      // Strictly silent when fingers are resting motionless on the paper
      val activeGoal = if (rawSpeed > 0.015f) {
        ((rawSpeed - 0.012f) / 0.55f).coerceIn(0f, 1f)
      } else {
        0f
      }
      val gAlpha = if (activeGoal > motionGain) gainAttack else gainRelease
      motionGain += (activeGoal - motionGain) * gAlpha

      val brushSample = when (brush) {
        BrushType.CRAYON -> synthesizeSamsungCrayon(rawSpeed, smoothPressure)
        BrushType.GOUACHE -> synthesizeGouache(rawSpeed, smoothPressure)
        BrushType.WATERCOLOR -> synthesizeWatercolor(rawSpeed, smoothPressure)
        BrushType.SAND -> synthesizeSand(rawSpeed, smoothPressure)
      }

      var uiMix = 0f
      for (v in 0 until voices.size) {
        val voice = voices[v]
        if (voice.active) uiMix += voice.sample(dt)
      }

      reversalEnv *= reversalDecay
      touchDownEnv *= touchDownDecay
      sandTailEnv *= sandTailDecay
      if (reversalEnv < 1e-4f) reversalEnv = 0f
      if (touchDownEnv < 1e-4f) touchDownEnv = 0f
      if (sandTailEnv < 1e-4f) sandTailEnv = 0f

      val combined = masterLp.process(brushSample * smoothVoiceScale) + uiMix
      // Soft warm saturation prevents harsh digital clipping during 10-finger excitement
      val limited = tanh((combined * 1.15f).toDouble()).toFloat()
      val pcm = (limited * 30_500f).roundToInt().coerceIn(-32_767, 32_767)
      outPcm[i] = pcm.toShort()
    }
  }

  /**
   * **Samsung Galaxy Tab-style Wax Crayon Synthesizer**:
   * Reproduces the iconic cozy, tactile dry wax-on-heavy-paper scribble sound found in
   * Samsung Notes / Samsung Kids Art Studio / PENUP:
   * - Warm desk-backed paper body rub (460-820 Hz)
   * - Velocity-locked spatial paper-tooth ridge modulation (1,950-3,550 Hz)
   * - Sparse stick-slip wax grip micro-chirps (1,250-2,050 Hz)
   * - Crisp direction-reversal "zik-zak" scribble turn accent
   */
  private fun synthesizeSamsungCrayon(speed: Float, pressure: Float): Float {
    val env = (motionGain + reversalEnv * 0.42f + touchDownEnv * 0.16f).coerceIn(0f, 1.35f)
    if (env < 0.0008f) return 0f

    val white = nextWhite()
    val pink = nextPink(white)

    // Spatial paper-tooth ridge oscillator: phase advances with real finger speed!
    // Models rubbing rounded wax over cold-press drawing paper ridges spaced ~1.2 mm apart.
    val ridgeHz = 28f + speed * 145f
    crayonToothPhase += TWO_PI * ridgeHz * dt
    if (crayonToothPhase > TWO_PI) crayonToothPhase -= TWO_PI
    crayonSubPhase += TWO_PI * (ridgeHz * 0.43f + 7f) * dt
    if (crayonSubPhase > TWO_PI) crayonSubPhase -= TWO_PI

    // Textured AM envelope: bumpy gritty cadence at slow speeds, velvety scritch at fast scribbles
    val ridgeWave = 0.62f + 0.25f * sin(crayonToothPhase) + 0.13f * cos(crayonSubPhase * 2.1f)

    // 1. Warm desk-backed paper body rub (gives Samsung crayon its cozy woody fullness)
    val body = crayonBodyBp.process(pink) * (0.48f + pressure * 0.56f) * (0.85f + reversalEnv * 0.55f)

    // 2. Crisp dry wax-on-paper-tooth friction grit
    val toothNoise = white * 0.58f + pink * 0.42f
    val tooth = crayonToothBp.process(toothNoise) * ridgeWave * (0.34f + speed * 0.52f + pressure * 0.24f)

    // 3. Stick-slip wax micro-chirp impulses (subtle tactile wax bite on rough paper peaks)
    val biteProb = (speed * 0.011f + reversalEnv * 0.018f) * (0.55f + pressure * 0.85f)
    val impulse = if (nextFloat01() < biteProb) {
      (nextFloat01() - 0.5f) * (2.6f + pressure * 1.9f)
    } else {
      0f
    }
    val waxBite = crayonWaxBiteBp.process(impulse + white * 0.08f) * (0.28f + pressure * 0.34f)

    // Soft waxy warmth shaping
    val raw = (body * 0.82f + tooth * 0.72f + waxBite * 0.58f) * env
    return crayonSoftLp.process(raw) * 0.62f
  }

  /**
   * **Guache (Gouache)**: Thick, velvety, damp bristle sweep through creamy tempera paint.
   */
  private fun synthesizeGouache(speed: Float, pressure: Float): Float {
    val env = (motionGain + touchDownEnv * 0.28f).coerceIn(0f, 1.2f)
    if (env < 0.0008f) return 0f

    val white = nextWhite()
    val pink = nextPink(white)

    // Slow silky bristle-flex modulation
    gouacheLfoPhase += TWO_PI * (6f + speed * 14f) * dt
    if (gouacheLfoPhase > TWO_PI) gouacheLfoPhase -= TWO_PI
    val flex = 0.82f + 0.18f * sin(gouacheLfoPhase)

    val warmBristle = gouacheWarmBp.process(pink) * (0.72f + pressure * 0.48f) * flex
    val viscousSmear = gouacheViscousBp.process(pink * 0.8f + white * 0.2f) *
      (0.18f + speed * 0.32f) * (0.7f + reversalEnv * 0.45f)

    return (warmBristle * 0.90f + viscousSmear * 0.48f) * env * 0.52f
  }

  /**
   * **Aquarela (Watercolor)**: Airy soothing wet wash glide + delicate liquid micro-droplets.
   */
  private fun synthesizeWatercolor(speed: Float, pressure: Float): Float {
    val env = (motionGain + touchDownEnv * 0.20f).coerceIn(0f, 1.15f)
    if (env < 0.0008f) return 0f

    val white = nextWhite()
    val pink = nextPink(white)

    // Subtle stochastic liquid micro-droplet glints during active watery glides
    val dropProb = speed * 0.00018f * (0.6f + pressure * 0.7f)
    if (nextFloat01() < dropProb) {
      spawnWaterDroplet(
        amp = (0.025f + nextFloat01() * 0.032f) * env,
        baseFreq = 760f + nextFloat01() * 780f,
      )
    }

    val glide = wcWashBp.process(pink * 0.78f + white * 0.22f)
    val airy = wcAirLp.process(glide)
    return airy * (0.42f + speed * 0.38f + pressure * 0.20f) * env * 0.46f
  }

  /**
   * **Areia (Colored Craft Sand)**: Crisp granular Poisson micro-grain impulses
   * with a soft tumbling-grain tail after finger lift.
   */
  private fun synthesizeSand(speed: Float, pressure: Float): Float {
    val active = maxOf(motionGain, sandTailEnv * 0.52f)
    if (active < 0.0008f) return 0f

    // Poisson impulse train: individual sparkling mineral grains colliding on paper
    val grainRateHz = 140f + (speed * 1350f + sandTailEnv * 420f) * (0.6f + pressure * 0.75f)
    val prob = (grainRateHz * dt).coerceAtMost(0.38f)

    val grainImpulse = if (nextFloat01() < prob) {
      val size = nextFloat01()
      val sign = if ((rngState and 1) == 0) 1f else -1f
      sign * (0.45f + size * size * 2.4f)
    } else {
      0f
    }

    val fineBed = nextWhite() * (0.14f * motionGain * (0.5f + pressure * 0.5f))
    val sparkle = sandSparkleBp.process(grainImpulse + fineBed) * 0.78f
    val pebble = sandPebbleBp.process(grainImpulse * 0.72f + fineBed * 0.5f) * 0.52f

    return (sparkle + pebble) * (0.45f + active * 0.65f) * 0.56f
  }

  private fun retuneBrushFilters(brush: BrushType, speed: Float, pressure: Float) {
    val s = speed.coerceIn(0f, 1.3f)
    val p = pressure.coerceIn(0f, 1f)
    when (brush) {
      BrushType.CRAYON -> {
        val revBoost = reversalEnv * 190f
        crayonBodyBp.configureBandPass(460f + s * 220f - p * 65f + revBoost * 0.4f, 1.35f, sampleRate)
        crayonToothBp.configureBandPass(1950f + s * 1150f + p * 220f + revBoost, 1.85f, sampleRate)
        crayonWaxBiteBp.configureBandPass(1280f + s * 540f + p * 240f, 4.1f, sampleRate)
      }
      BrushType.GOUACHE -> {
        gouacheWarmBp.configureBandPass(230f + s * 240f - p * 40f, 0.85f, sampleRate)
        gouacheViscousBp.configureBandPass(780f + s * 380f + p * 120f, 2.0f, sampleRate)
      }
      BrushType.WATERCOLOR -> {
        wcWashBp.configureBandPass(420f + s * 520f + p * 80f, 0.72f, sampleRate)
        wcAirLp.configureLowPass(1700f + s * 1200f, 0.707f, sampleRate)
      }
      BrushType.SAND -> {
        sandSparkleBp.configureBandPass(3500f + s * 1550f + p * 280f, 1.45f, sampleRate)
        sandPebbleBp.configureBandPass(1300f + s * 560f, 1.35f, sampleRate)
      }
    }
  }

  private fun spawnWaterDroplet(amp: Float, baseFreq: Float, delaySec: Float = 0f) {
    // Minnaert bubble acoustics: gentle quick upward pitch bend sounds unmistakably wet
    spawnVoice(
      freqStart = baseFreq,
      freqEnd = baseFreq * 1.42f,
      amp = amp,
      durationSec = 0.032f + nextFloat01() * 0.018f,
      delaySec = delaySec,
      harmonicMix = 0.04f,
    )
  }

  private fun spawnVoice(
    freqStart: Float,
    freqEnd: Float = freqStart,
    amp: Float,
    durationSec: Float,
    delaySec: Float = 0f,
    harmonicMix: Float = 0.18f,
  ) {
    val voice = voices[nextVoiceIdx]
    nextVoiceIdx = (nextVoiceIdx + 1) % voices.size
    voice.trigger(freqStart, freqEnd, amp, durationSec, delaySec, harmonicMix)
  }

  fun reset() {
    smoothSpeed = 0f
    targetSpeed = 0f
    motionGain = 0f
    reversalEnv = 0f
    touchDownEnv = 0f
    sandTailEnv = 0f
    previewTimerSec = 0f
    crayonBodyBp.reset()
    crayonToothBp.reset()
    crayonWaxBiteBp.reset()
    crayonSoftLp.reset()
    gouacheWarmBp.reset()
    gouacheViscousBp.reset()
    wcWashBp.reset()
    wcAirLp.reset()
    sandSparkleBp.reset()
    sandPebbleBp.reset()
    masterLp.reset()
    for (v in voices) v.active = false
  }

  private fun nextRand(): Int {
    var x = rngState
    x = x xor (x shl 13)
    x = x xor (x ushr 17)
    x = x xor (x shl 5)
    rngState = x
    return x
  }

  private fun nextFloat01(): Float = ((nextRand() ushr 8) and 0xFFFFFF) / 16777215f

  private fun nextWhite(): Float = nextFloat01() * 2f - 1f

  /** Paul Kellet economy pink noise filter (~ -3 dB/octave warm natural spectrum). */
  private fun nextPink(white: Float): Float {
    pk0 = 0.99886f * pk0 + white * 0.0555179f
    pk1 = 0.99332f * pk1 + white * 0.0750759f
    pk2 = 0.96900f * pk2 + white * 0.1538520f
    pk3 = 0.86650f * pk3 + white * 0.3104856f
    pk4 = 0.55000f * pk4 + white * 0.5329522f
    pk5 = -0.7616f * pk5 - white * 0.0168980f
    val pink = (pk0 + pk1 + pk2 + pk3 + pk4 + pk5 + pk6 + white * 0.5362f) * 0.16f
    pk6 = white * 0.115926f
    return pink
  }
}
