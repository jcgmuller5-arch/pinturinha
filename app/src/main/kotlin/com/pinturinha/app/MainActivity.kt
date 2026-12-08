package com.pinturinha.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pinturinha.app.data.MediaStoreArtworkRepository
import com.pinturinha.app.domain.audio.BrushSoundSynth
import com.pinturinha.app.domain.model.StudioEffect
import com.pinturinha.app.engine.AudioTrackOutput
import com.pinturinha.app.engine.BrushHapticsEngine
import com.pinturinha.app.engine.PaintingEngine
import com.pinturinha.app.ui.StudioScreen
import com.pinturinha.app.ui.StudioViewModel
import com.pinturinha.app.ui.components.CelebrationKind
import com.pinturinha.app.ui.components.PaintingSurfaceView
import com.pinturinha.app.ui.theme.PinturinhaTheme

/**
 * Single-activity host for **Pinturinha**.
 *
 * Launches directly onto the drawing paper (zero menus or text prompts blocking a 3-year-old!)
 * with sticky immersive full-screen system bars, lifecycle-safe low-latency audio synthesis,
 * brush-specific tactile haptics, and automatic draft preservation.
 */
class MainActivity : ComponentActivity() {

  private val viewModel: StudioViewModel by viewModels {
    StudioViewModel.factory(MediaStoreArtworkRepository(applicationContext))
  }

  private lateinit var paintingEngine: PaintingEngine
  private lateinit var audioOutput: AudioTrackOutput
  private lateinit var hapticsEngine: BrushHapticsEngine
  private var surfaceViewRef: PaintingSurfaceView? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT),
    )
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    enterImmersiveMode()

    paintingEngine = PaintingEngine(displayDensity = resources.displayMetrics.density.coerceAtLeast(1f))
    audioOutput = AudioTrackOutput(applicationContext)
    hapticsEngine = BrushHapticsEngine(applicationContext)

    // Restore the child's previous painting seamlessly if one was saved on background
    viewModel.restoreDraft { draftBitmap ->
      paintingEngine.loadDraftBitmap(draftBitmap)
      surfaceViewRef?.refreshFromEngine()
    }

    setContent {
      PinturinhaTheme {
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        var celebrationKind by remember { mutableStateOf<CelebrationKind?>(null) }
        var celebrationKey by remember { mutableIntStateOf(0) }
        var wiggleClearKey by remember { mutableIntStateOf(0) }

        LaunchedEffect(uiState.isSoundEnabled) {
          audioOutput.isEnabled = uiState.isSoundEnabled
        }
        LaunchedEffect(uiState.isHapticsEnabled) {
          hapticsEngine.isEnabled = uiState.isHapticsEnabled
        }

        LaunchedEffect(Unit) {
          viewModel.effects.collect { effect ->
            when (effect) {
              StudioEffect.CelebrateSaved -> {
                audioOutput.playUiSound(BrushSoundSynth.UiSound.SaveFanfare)
                hapticsEngine.onCelebrationPulse()
                celebrationKind = CelebrationKind.SAVED
                celebrationKey++
              }
              StudioEffect.CelebrateNewPaper -> {
                audioOutput.playUiSound(BrushSoundSynth.UiSound.ClearSparkle)
                hapticsEngine.onCelebrationPulse()
                celebrationKind = CelebrationKind.NEW_PAPER
                celebrationKey++
              }
              StudioEffect.HintHoldToClear -> {
                hapticsEngine.onHoldClearTick(0.15f)
                wiggleClearKey++
              }
              StudioEffect.SaveFailed -> {
                hapticsEngine.onHoldClearTick(0.25f)
              }
            }
          }
        }

        StudioScreen(
          uiState = uiState,
          engine = paintingEngine,
          audioOutput = audioOutput,
          hapticsEngine = hapticsEngine,
          celebrationKind = celebrationKind,
          celebrationKey = celebrationKey,
          wiggleClearKey = wiggleClearKey,
          onSurfaceViewReady = { view -> surfaceViewRef = view },
          onSelectBrush = { brush ->
            viewModel.selectBrush(brush)
            paintingEngine.currentBrush = brush
            hapticsEngine.onBrushPicked(brush)
            audioOutput.playUiSound(BrushSoundSynth.UiSound.BrushPreview(brush))
          },
          onSelectColor = { color ->
            viewModel.selectColor(color)
            paintingEngine.currentColor = color
            hapticsEngine.onColorPicked()
            audioOutput.playUiSound(BrushSoundSynth.UiSound.ColorNote(color))
          },
          onUndo = {
            if (paintingEngine.undo()) {
              hapticsEngine.onColorPicked()
              audioOutput.playUiSound(BrushSoundSynth.UiSound.UndoSwoosh)
              surfaceViewRef?.refreshFromEngine()
            }
          },
          onClearHoldTick = { progress ->
            hapticsEngine.onHoldClearTick(progress)
            audioOutput.playUiSound(BrushSoundSynth.UiSound.HoldTick(progress))
          },
          onClearQuickTap = {
            viewModel.onQuickTapClear()
          },
          onClearConfirmed = {
            if (paintingEngine.clearCanvas()) {
              surfaceViewRef?.refreshFromEngine()
              viewModel.onCanvasCleared(canUndo = paintingEngine.canUndo)
            }
          },
          onSave = {
            viewModel.saveArtwork { paintingEngine.exportCompositeBitmap() }
          },
          onToggleSound = {
            viewModel.toggleSound()
            hapticsEngine.onColorPicked()
          },
          onToggleHaptics = {
            viewModel.toggleHaptics()
          },
          onCanvasStateChanged = { canUndo, isEmpty, activeFingers ->
            viewModel.onCanvasStateChanged(canUndo, isEmpty, activeFingers)
          },
          onCelebrationFinished = {
            celebrationKind = null
          },
        )
      }
    }
  }

  override fun onWindowFocusChanged(hasFocus: Boolean) {
    super.onWindowFocusChanged(hasFocus)
    if (hasFocus) {
      enterImmersiveMode()
    }
  }

  override fun onStart() {
    super.onStart()
    audioOutput.isEnabled = viewModel.uiState.value.isSoundEnabled
    audioOutput.start()
  }

  override fun onStop() {
    super.onStop()
    paintingEngine.cancelAllPointers()
    audioOutput.stop()
    viewModel.saveDraftAsync { paintingEngine.exportArtworkOverlayBitmap() }
  }

  override fun onDestroy() {
    surfaceViewRef = null
    audioOutput.release()
    paintingEngine.release()
    super.onDestroy()
  }

  private fun enterImmersiveMode() {
    val controller = WindowCompat.getInsetsController(window, window.decorView)
    controller.systemBarsBehavior =
      WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    controller.hide(WindowInsetsCompat.Type.systemBars())
  }
}
