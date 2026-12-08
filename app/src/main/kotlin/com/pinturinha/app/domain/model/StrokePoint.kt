package com.pinturinha.app.domain.model

/**
 * Unprocessed pointer sample captured from MotionEvent (including sub-frame historical points).
 */
data class RawTouchSample(
  val pointerId: Int,
  val x: Float,
  val y: Float,
  val rawPressure: Float,
  val contactSize: Float,
  val touchMajorPx: Float,
  val timestampNanos: Long,
  val isStylus: Boolean = false,
)

/**
 * Filtered, multi-modal touch point ready for painting, sound synthesis, and haptics.
 */
data class NormalizedStrokePoint(
  val pointerId: Int,
  val x: Float,
  val y: Float,
  val pressure: Float,
  val velocityPxPerSec: Float,
  val directionRad: Float,
  val distanceFromPrevPx: Float,
  val isDirectionReversal: Boolean,
  val isInitialTouch: Boolean,
  val timestampNanos: Long,
)

/**
 * Aggregated real-time motion parameters streamed lock-free to the DSP audio thread.
 */
data class MotionAcousticSnapshot(
  val brush: BrushType = BrushType.CRAYON,
  val activePointerCount: Int = 0,
  val speedNorm: Float = 0f,
  val pressureNorm: Float = 0f,
  val distanceIncrementDp: Float = 0f,
  val reversalAccent: Float = 0f,
  val touchDownAccent: Float = 0f,
)

/**
 * Immutable UI state rendered by the Pinturinha Compose studio screen.
 */
data class StudioUiState(
  val selectedBrush: BrushType = BrushType.CRAYON,
  val selectedColor: PaletteColor = PaletteColor.RED,
  val canUndo: Boolean = false,
  val isSoundEnabled: Boolean = true,
  val isHapticsEnabled: Boolean = true,
  val activeFingerCount: Int = 0,
  val isSaving: Boolean = false,
  val isCanvasEmpty: Boolean = true,
)

/**
 * One-shot celebratory / feedback effects emitted by the ViewModel.
 */
sealed interface StudioEffect {
  data object CelebrateSaved : StudioEffect
  data object CelebrateNewPaper : StudioEffect
  data object SaveFailed : StudioEffect
  data object HintHoldToClear : StudioEffect
}
