package com.pinturinha.app.engine

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Process
import com.pinturinha.app.domain.audio.BrushSoundSynth
import com.pinturinha.app.domain.model.MotionAcousticSnapshot
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Low-latency streaming [AudioTrack] host for [BrushSoundSynth].
 *
 * Uses a dedicated high-priority audio rendering thread with lock-free motion snapshots
 * (`AtomicReference`) and queued one-shot UI sound triggers (`ConcurrentLinkedQueue`).
 * Lifecycle-aware: call [start] in `onStart`/`onResume`, [stop] in `onStop`, and [release] on destroy.
 */
class AudioTrackOutput(context: Context) {

  private val sampleRate: Int = resolveNativeSampleRate(context)
  private val synth = BrushSoundSynth(sampleRate = sampleRate)
  private val blockFrames: Int = (sampleRate / 125).coerceIn(256, 512) // ~8 ms ultra-responsive blocks

  private val enabled = AtomicBoolean(true)
  private val running = AtomicBoolean(false)
  private val latestSnapshot = AtomicReference(MotionAcousticSnapshot())
  @Volatile private var lastMotionUpdateNanos: Long = 0L
  private val pendingUiSounds = ConcurrentLinkedQueue<BrushSoundSynth.UiSound>()

  private var audioThread: Thread? = null

  var isEnabled: Boolean
    get() = enabled.get()
    set(value) {
      val prev = enabled.getAndSet(value)
      if (!value && prev) {
        latestSnapshot.set(MotionAcousticSnapshot())
        pendingUiSounds.clear()
      }
    }

  fun updateMotion(snapshot: MotionAcousticSnapshot) {
    if (!enabled.get()) return
    // Preserve unconsumed one-shot reversal / touch-down accents between blocks
    val prev = latestSnapshot.get()
    val merged = if (prev.brush == snapshot.brush && snapshot.activePointerCount > 0) {
      snapshot.copy(
        reversalAccent = maxOf(snapshot.reversalAccent, prev.reversalAccent * 0.5f),
        touchDownAccent = maxOf(snapshot.touchDownAccent, prev.touchDownAccent * 0.5f),
      )
    } else {
      snapshot
    }
    latestSnapshot.set(merged)
    lastMotionUpdateNanos = System.nanoTime()
  }

  fun playUiSound(sound: BrushSoundSynth.UiSound) {
    if (!enabled.get()) return
    if (pendingUiSounds.size < 8) {
      pendingUiSounds.offer(sound)
    }
  }

  @Synchronized
  fun start() {
    if (running.get()) return
    running.set(true)
    audioThread = Thread(::runAudioLoop, "PinturinhaAudio").apply {
      isDaemon = true
      start()
    }
  }

  @Synchronized
  fun stop() {
    running.set(false)
    audioThread?.let { t ->
      try {
        t.join(250L)
      } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
      }
    }
    audioThread = null
  }

  fun release() {
    stop()
    pendingUiSounds.clear()
  }

  private fun runAudioLoop() {
    try {
      Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
    } catch (_: Throwable) {
      // Safe fallback if thread priority call is restricted
    }

    val minBufBytes = AudioTrack.getMinBufferSize(
      sampleRate,
      AudioFormat.CHANNEL_OUT_MONO,
      AudioFormat.ENCODING_PCM_16BIT,
    )
    if (minBufBytes <= 0) {
      running.set(false)
      return
    }
    val bufferBytes = maxOf(minBufBytes, blockFrames * 2 * 3)

    val track = try {
      AudioTrack.Builder()
        .setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
            .build(),
        )
        .setAudioFormat(
          AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(sampleRate)
            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
            .build(),
        )
        .setBufferSizeInBytes(bufferBytes)
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
        .build()
    } catch (_: Throwable) {
      running.set(false)
      return
    }

    val pcm = ShortArray(blockFrames)
    synth.reset()

    try {
      track.play()
      while (running.get()) {
        if (!enabled.get()) {
          pcm.fill(0)
          synth.reset()
          track.write(pcm, 0, pcm.size, AudioTrack.WRITE_BLOCKING)
          continue
        }

        // Drain queued joyful UI notes / brush preview clicks
        while (true) {
          val ui = pendingUiSounds.poll() ?: break
          synth.triggerUiSound(ui)
        }

        // Read & consume one-shot accents so impulses fire exactly once
        val snap = latestSnapshot.get()
        if (snap.reversalAccent > 0f || snap.touchDownAccent > 0f) {
          latestSnapshot.compareAndSet(
            snap,
            snap.copy(reversalAccent = 0f, touchDownAccent = 0f),
          )
        }

        // If finger stopped moving for >55 ms, fade friction cleanly to silence
        val ageNanos = System.nanoTime() - lastMotionUpdateNanos
        val isStale = ageNanos > 55_000_000L
        synth.applyMotion(snap, staleDecay = isStale)
        synth.renderBlock(pcm, blockFrames)

        val written = track.write(pcm, 0, blockFrames, AudioTrack.WRITE_BLOCKING)
        if (written < 0) break
      }
    } catch (_: Throwable) {
      // Gracefully exit audio loop on route loss / shutdown
    } finally {
      try {
        track.pause()
        track.flush()
        track.stop()
      } catch (_: Throwable) {
      }
      try {
        track.release()
      } catch (_: Throwable) {
      }
    }
  }

  private fun resolveNativeSampleRate(context: Context): Int {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    val prop = am?.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
    return if (prop != null && prop in 22_050..96_000) prop else 48_000
  }
}
