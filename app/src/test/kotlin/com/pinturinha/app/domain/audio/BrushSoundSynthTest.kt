package com.pinturinha.app.domain.audio

import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.MotionAcousticSnapshot
import com.pinturinha.app.domain.model.PaletteColor
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class BrushSoundSynthTest {

  @Test
  fun stationaryFingerProducesSilence() {
    val synth = BrushSoundSynth(sampleRate = 48_000)
    val pcm = ShortArray(512)
    val still = MotionAcousticSnapshot(brush = BrushType.CRAYON, activePointerCount = 1, speedNorm = 0f, pressureNorm = 0.6f)
    repeat(10) {
      synth.applyMotion(still, staleDecay = false)
      synth.renderBlock(pcm)
    }
    assertTrue("Stationary finger should be silent, rms=${rms(pcm)}", rms(pcm) < 5.0)
  }

  @Test
  fun allFourBrushesProduceDistinctBoundedAudioWhenMoving() {
    val rmsMap = HashMap<BrushType, Double>()
    val zcrMap = HashMap<BrushType, Double>()

    for (brush in BrushType.entries) {
      val synth = BrushSoundSynth(sampleRate = 48_000)
      val snap = MotionAcousticSnapshot(
        brush = brush,
        activePointerCount = 1,
        speedNorm = 0.65f,
        pressureNorm = 0.70f,
      )
      val pcm = ShortArray(4096)
      // Warm up envelopes
      repeat(12) {
        synth.applyMotion(snap, staleDecay = false)
        synth.renderBlock(pcm, 512)
      }
      // Measure sustained texture
      synth.applyMotion(snap, staleDecay = false)
      synth.renderBlock(pcm, pcm.size)

      val energy = rms(pcm)
      val peak = pcm.maxOf { abs(it.toInt()) }
      val zcr = zeroCrossingRate(pcm)
      rmsMap[brush] = energy
      zcrMap[brush] = zcr

      assertTrue("$brush produced too little signal ($energy)", energy > 120.0)
      assertTrue("$brush exceeded safe headroom ($peak)", peak <= 32_767)
    }

    // Verify spectral ordering matches real physical materials:
    // Dry sparkling sand is brighter (higher ZCR) than warm creamy gouache & soft watercolor;
    // Samsung-style wax crayon has crisper mid-high tooth than velvety gouache.
    assertTrue(
      "Expected SAND ZCR (${zcrMap[BrushType.SAND]}) > GOUACHE ZCR (${zcrMap[BrushType.GOUACHE]})",
      zcrMap[BrushType.SAND]!! > zcrMap[BrushType.GOUACHE]!! * 1.8,
    )
    assertTrue(
      "Expected CRAYON ZCR (${zcrMap[BrushType.CRAYON]}) > GOUACHE ZCR (${zcrMap[BrushType.GOUACHE]})",
      zcrMap[BrushType.CRAYON]!! > zcrMap[BrushType.GOUACHE]!! * 1.15,
    )
    assertTrue(
      "Expected SAND ZCR (${zcrMap[BrushType.SAND]}) > WATERCOLOR ZCR (${zcrMap[BrushType.WATERCOLOR]})",
      zcrMap[BrushType.SAND]!! > zcrMap[BrushType.WATERCOLOR]!! * 1.5,
    )
  }

  @Test
  fun crayonDirectionReversalCreatesAudibleAccent() {
    val steadySynth = BrushSoundSynth(48_000)
    val revSynth = BrushSoundSynth(48_000)
    val baseSnap = MotionAcousticSnapshot(BrushType.CRAYON, activePointerCount = 1, speedNorm = 0.5f, pressureNorm = 0.65f)
    val warm = ShortArray(512)
    repeat(8) {
      steadySynth.applyMotion(baseSnap, false)
      steadySynth.renderBlock(warm)
      revSynth.applyMotion(baseSnap, false)
      revSynth.renderBlock(warm)
    }

    val steadyOut = ShortArray(1024)
    val revOut = ShortArray(1024)
    steadySynth.applyMotion(baseSnap, false)
    steadySynth.renderBlock(steadyOut)

    revSynth.applyMotion(baseSnap.copy(reversalAccent = 1.0f), false)
    revSynth.renderBlock(revOut)

    assertTrue(
      "Reversal accent (${rms(revOut)}) should boost Samsung-style crayon scribble energy over steady (${rms(steadyOut)})",
      rms(revOut) > rms(steadyOut) * 1.15,
    )
  }

  @Test
  fun colorNotesAndCelebrationFanfareSynthesizeCleanly() {
    val synth = BrushSoundSynth(48_000)
    val pcm = ShortArray(2048)
    for (color in PaletteColor.entries) {
      synth.triggerUiSound(BrushSoundSynth.UiSound.ColorNote(color))
      synth.renderBlock(pcm)
      assertTrue("Color note $color should produce audible marimba output", rms(pcm) > 300.0)
    }
    synth.reset()
    synth.triggerUiSound(BrushSoundSynth.UiSound.SaveFanfare)
    synth.renderBlock(pcm)
    assertTrue("Save fanfare should produce audible chime", rms(pcm) > 250.0)
  }

  private fun rms(samples: ShortArray): Double {
    var sum = 0.0
    for (s in samples) {
      val v = s.toDouble()
      sum += v * v
    }
    return sqrt(sum / samples.size)
  }

  private fun zeroCrossingRate(samples: ShortArray): Double {
    var crossings = 0
    for (i in 1 until samples.size) {
      if ((samples[i - 1] >= 0 && samples[i] < 0) || (samples[i - 1] < 0 && samples[i] >= 0)) {
        crossings++
      }
    }
    return crossings.toDouble() / samples.size
  }
}
