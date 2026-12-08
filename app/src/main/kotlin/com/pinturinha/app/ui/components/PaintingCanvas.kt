package com.pinturinha.app.ui.components

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas as AndroidCanvas
import android.view.MotionEvent
import android.view.View
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.viewinterop.AndroidView
import com.pinturinha.app.R
import com.pinturinha.app.domain.color.PigmentMixer
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.MotionAcousticSnapshot
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.domain.model.RawTouchSample
import com.pinturinha.app.engine.AudioTrackOutput
import com.pinturinha.app.engine.BrushHapticsEngine
import com.pinturinha.app.engine.PaintingEngine
import com.pinturinha.app.ui.theme.PaperBase
import kotlin.math.cos
import kotlin.math.sin

/**
 * High-performance low-latency multi-touch painting surface embedded seamlessly in Compose.
 *
 * - Captures **all simultaneous fingers** (10+ touch points) independently by pointer ID
 * - Reads **sub-frame historical MotionEvent samples** + unbuffered dispatch for silky curves
 * - Extracts hardware **pressure**, **contact size (`touchMajor`)**, and **stylus type**
 * - Streams real-time kinematics to [AudioTrackOutput] and [BrushHapticsEngine]
 * - Renders a charming illustrated placeholder inside Compose `@Preview` (`LocalInspectionMode`)
 */
@Composable
fun PaintingCanvas(
  selectedBrush: BrushType,
  selectedColor: PaletteColor,
  engine: PaintingEngine?,
  audioOutput: AudioTrackOutput?,
  hapticsEngine: BrushHapticsEngine?,
  onSurfaceViewReady: (PaintingSurfaceView) -> Unit,
  onCanvasStateChanged: (canUndo: Boolean, isEmpty: Boolean, activeFingers: Int) -> Unit,
  modifier: Modifier = Modifier,
) {
  val description = stringResource(R.string.canvas_description)

  if (LocalInspectionMode.current || engine == null) {
    PreviewSamplePaperCanvas(modifier = modifier.semantics { contentDescription = description })
    return
  }

  AndroidView(
    modifier = modifier.semantics { contentDescription = description },
    factory = { ctx ->
      PaintingSurfaceView(
        context = ctx,
        engine = engine,
        audioOutput = audioOutput,
        hapticsEngine = hapticsEngine,
        onStateChanged = onCanvasStateChanged,
      ).also { view ->
        view.contentDescription = description
        onSurfaceViewReady(view)
      }
    },
    update = { view ->
      engine.currentBrush = selectedBrush
      engine.currentColor = selectedColor
      view.onStateChanged = onCanvasStateChanged
    },
  )
}

/**
 * Custom low-latency Android [View] handling raw multi-touch [MotionEvent] dispatch
 * without triggering Jetpack Compose recompositions on every 120 Hz touch frame.
 */
@SuppressLint("ViewConstructor")
class PaintingSurfaceView(
  context: Context,
  private val engine: PaintingEngine,
  private val audioOutput: AudioTrackOutput?,
  private val hapticsEngine: BrushHapticsEngine?,
  var onStateChanged: (canUndo: Boolean, isEmpty: Boolean, activeFingers: Int) -> Unit,
) : View(context) {

  private val density: Float = resources.displayMetrics.density.coerceAtLeast(1f)
  private val sampleScratch = ArrayList<RawTouchSample>(16)
  private var particleLoopScheduled = false

  private val particleFrameRunnable = Runnable {
    particleLoopScheduled = false
    val more = engine.stepParticles(System.nanoTime())
    invalidate()
    if (more) {
      scheduleParticleFrame()
    }
  }

  init {
    isClickable = true
    isFocusable = true
  }

  override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
    super.onSizeChanged(w, h, oldw, oldh)
    engine.onSurfaceSizeChanged(w, h)
    notifyState()
    invalidate()
  }

  override fun onDraw(canvas: AndroidCanvas) {
    super.onDraw(canvas)
    engine.drawToCanvas(canvas, width, height)
  }

  @SuppressLint("ClickableViewAccessibility")
  override fun onTouchEvent(event: MotionEvent): Boolean {
    if (!engine.isReady) return false

    // Prevent parent scroll/edge containers from cancelling wide toddler finger sweeps
    parent?.requestDisallowInterceptTouchEvent(true)
    // Ultra-low latency unbuffered dispatch so paint follows fingertips instantaneously
    requestUnbufferedDispatch(event)

    val action = event.actionMasked
    val nowNanos = System.nanoTime()

    when (action) {
      MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
        val idx = event.actionIndex
        val sample = extractSample(event, idx, nowNanos)
        val norm = engine.onPointerDown(sample)
        hapticsEngine?.onBrushTouchDown(engine.currentBrush, norm.pressure)
        audioOutput?.updateMotion(
          engine.buildAcousticSnapshot(
            movedDistDp = 0f,
            maxSpeedDpPerSec = 0f,
            reversalAccent = 0f,
            touchDownAccent = 0.55f + norm.pressure * 0.45f,
          ),
        )
        if (engine.hasActiveParticles) scheduleParticleFrame()
        notifyState()
        invalidate()
        return true
      }

      MotionEvent.ACTION_MOVE -> {
        val histSize = event.historySize
        val ptrCount = event.pointerCount
        var totalDeltaDp = 0f
        var maxSpeedDp = 0f
        var maxPressure = 0f
        var hadReversal = false

        for (pIdx in 0 until ptrCount) {
          val ptrId = event.getPointerId(pIdx)
          val isStylus = event.getToolType(pIdx) == MotionEvent.TOOL_TYPE_STYLUS
          sampleScratch.clear()

          // Replay all sub-frame historical touch points for silky 120/240 Hz curves
          for (h in 0 until histSize) {
            val histTimeNs = event.getHistoricalEventTime(h) * 1_000_000L
            sampleScratch.add(
              RawTouchSample(
                pointerId = ptrId,
                x = event.getHistoricalX(pIdx, h),
                y = event.getHistoricalY(pIdx, h),
                rawPressure = event.getHistoricalPressure(pIdx, h),
                contactSize = event.getHistoricalSize(pIdx, h),
                touchMajorPx = event.getHistoricalTouchMajor(pIdx, h),
                timestampNanos = histTimeNs,
                isStylus = isStylus,
              ),
            )
          }

          sampleScratch.add(
            RawTouchSample(
              pointerId = ptrId,
              x = event.getX(pIdx),
              y = event.getY(pIdx),
              rawPressure = event.getPressure(pIdx),
              contactSize = event.getSize(pIdx),
              touchMajorPx = event.getTouchMajor(pIdx),
              timestampNanos = event.eventTime * 1_000_000L,
              isStylus = isStylus,
            ),
          )

          val lastNorm = engine.onPointerMoveSamples(sampleScratch)
          if (lastNorm != null) {
            val dDp = lastNorm.distanceFromPrevPx / density
            totalDeltaDp += dDp
            val spDp = lastNorm.velocityPxPerSec / density
            if (spDp > maxSpeedDp) maxSpeedDp = spDp
            if (lastNorm.pressure > maxPressure) maxPressure = lastNorm.pressure
            if (lastNorm.isDirectionReversal) hadReversal = true
          }
        }

        if (totalDeltaDp > 0.05f || hadReversal) {
          hapticsEngine?.onBrushMove(
            brush = engine.currentBrush,
            deltaDistDp = totalDeltaDp / ptrCount.coerceAtLeast(1),
            pressure = maxPressure,
            isDirectionReversal = hadReversal,
          )
          audioOutput?.updateMotion(
            engine.buildAcousticSnapshot(
              movedDistDp = totalDeltaDp,
              maxSpeedDpPerSec = maxSpeedDp,
              reversalAccent = if (hadReversal) 0.92f else 0f,
              touchDownAccent = 0f,
            ),
          )
        }
        if (engine.hasActiveParticles) scheduleParticleFrame()
        invalidate()
        return true
      }

      MotionEvent.ACTION_POINTER_UP -> {
        val idx = event.actionIndex
        engine.onPointerUp(event.getPointerId(idx))
        if (engine.activeFingerCount == 0) {
          hapticsEngine?.onPointerAllUp()
          audioOutput?.updateMotion(MotionAcousticSnapshot(brush = engine.currentBrush))
        }
        notifyState()
        invalidate()
        return true
      }

      MotionEvent.ACTION_UP -> {
        val idx = event.actionIndex
        engine.onPointerUp(event.getPointerId(idx))
        if (engine.activeFingerCount > 0) {
          engine.cancelAllPointers()
        }
        hapticsEngine?.onPointerAllUp()
        audioOutput?.updateMotion(MotionAcousticSnapshot(brush = engine.currentBrush))
        notifyState()
        invalidate()
        return true
      }

      MotionEvent.ACTION_CANCEL -> {
        engine.cancelAllPointers()
        hapticsEngine?.onPointerAllUp()
        audioOutput?.updateMotion(MotionAcousticSnapshot(brush = engine.currentBrush))
        notifyState()
        invalidate()
        return true
      }
    }
    return super.onTouchEvent(event)
  }

  override fun onDetachedFromWindow() {
    removeCallbacks(particleFrameRunnable)
    particleLoopScheduled = false
    super.onDetachedFromWindow()
  }

  fun refreshFromEngine() {
    notifyState()
    invalidate()
  }

  private fun scheduleParticleFrame() {
    if (particleLoopScheduled) return
    particleLoopScheduled = true
    postOnAnimation(particleFrameRunnable)
  }

  private fun notifyState() {
    onStateChanged(engine.canUndo, engine.isCanvasEmpty, engine.activeFingerCount)
  }

  private fun extractSample(event: MotionEvent, index: Int, fallbackNanos: Long): RawTouchSample {
    val timeNs = if (event.eventTime > 0L) event.eventTime * 1_000_000L else fallbackNanos
    return RawTouchSample(
      pointerId = event.getPointerId(index),
      x = event.getX(index),
      y = event.getY(index),
      rawPressure = event.getPressure(index),
      contactSize = event.getSize(index),
      touchMajorPx = event.getTouchMajor(index),
      timestampNanos = timeNs,
      isStylus = event.getToolType(index) == MotionEvent.TOOL_TYPE_STYLUS,
    )
  }
}

/**
 * Sample drawing rendered exclusively in Android Studio / Compose Preview inspection mode
 * showing spectral watercolor overlaps (Yellow + Blue = Green, Red + Yellow = Orange),
 * playful crayon scribbles, gouache smile, and sparkling sand dots.
 */
@Composable
private fun PreviewSamplePaperCanvas(modifier: Modifier = Modifier) {
  val wcYellow = Color(PigmentMixer.mixGlazes(PaletteColor.YELLOW to 0.72f))
  val wcBlue = Color(PigmentMixer.mixGlazes(PaletteColor.BLUE to 0.72f))
  val wcGreenMix = Color(PigmentMixer.mixGlazes(PaletteColor.YELLOW to 0.72f, PaletteColor.BLUE to 0.72f))
  val wcRed = Color(PigmentMixer.mixGlazes(PaletteColor.RED to 0.68f))
  val wcOrangeMix = Color(PigmentMixer.mixGlazes(PaletteColor.RED to 0.68f, PaletteColor.YELLOW to 0.72f))
  val wcPurpleMix = Color(PigmentMixer.mixGlazes(PaletteColor.RED to 0.68f, PaletteColor.BLUE to 0.72f))

  Canvas(modifier = modifier.fillMaxSize().background(PaperBase)) {
    val w = size.width
    val h = size.height
    val r = minOf(w, h) * 0.21f

    val cRed = Offset(w * 0.34f, h * 0.45f)
    val cYellow = Offset(w * 0.45f, h * 0.35f)
    val cBlue = Offset(w * 0.54f, h * 0.46f)

    fun circlePath(c: Offset, radius: Float) = Path().apply {
      addOval(Rect(c.x - radius, c.y - radius, c.x + radius, c.y + radius))
    }

    val pRed = circlePath(cRed, r)
    val pYellow = circlePath(cYellow, r)
    val pBlue = circlePath(cBlue, r)

    // Base translucent watercolor washes with subtle capillary pooled rims
    drawPath(pRed, color = wcRed.copy(alpha = 0.80f))
    drawPath(pYellow, color = wcYellow.copy(alpha = 0.82f))
    drawPath(pBlue, color = wcBlue.copy(alpha = 0.78f))

    // Exact lens intersections filled with true 6-band spectral PigmentMixer colors!
    val redYellow = Path().apply { op(pRed, pYellow, PathOperation.Intersect) }
    val yellowBlue = Path().apply { op(pYellow, pBlue, PathOperation.Intersect) }
    val redBlue = Path().apply { op(pRed, pBlue, PathOperation.Intersect) }
    drawPath(redYellow, color = wcOrangeMix.copy(alpha = 0.92f))
    drawPath(yellowBlue, color = wcGreenMix.copy(alpha = 0.92f))
    drawPath(redBlue, color = wcPurpleMix.copy(alpha = 0.90f))

    // Delicate dried-edge watercolor rims
    drawCircle(wcRed.copy(alpha = 0.36f), r, cRed, style = Stroke(width = 3.5f))
    drawCircle(wcYellow.copy(alpha = 0.38f), r, cYellow, style = Stroke(width = 3.5f))
    drawCircle(wcBlue.copy(alpha = 0.36f), r, cBlue, style = Stroke(width = 3.5f))

    // Joyful gouache creamy wave
    val wave = Path().apply {
      moveTo(w * 0.16f, h * 0.74f)
      cubicTo(w * 0.36f, h * 0.60f, w * 0.62f, h * 0.84f, w * 0.84f, h * 0.64f)
    }
    drawPath(
      path = wave,
      color = Color(PaletteColor.VIOLET.argb),
      style = Stroke(width = minOf(w, h) * 0.044f, cap = StrokeCap.Round),
    )
    drawPath(
      path = wave,
      color = Color(PaletteColor.VIOLET.highlightArgb).copy(alpha = 0.42f),
      style = Stroke(width = minOf(w, h) * 0.016f, cap = StrokeCap.Round),
    )

    // Sparkling colored sand splash in upper-right
    val sandCenter = Offset(w * 0.77f, h * 0.35f)
    val sandSpan = minOf(w, h) * 0.13f
    for (i in 0 until 135) {
      val a = i * 2.39996f // Golden-angle organic scatter
      val frac = ((i * 37) % 100) / 100f
      val d = frac * frac * sandSpan + (i % 7) * 2.2f
      val sx = sandCenter.x + cos(a) * d
      val sy = sandCenter.y + sin(a) * d
      val col = when {
        i % 9 == 0 -> Color(0xFFFFF4BD)
        i % 4 == 0 -> Color(PaletteColor.ORANGE.highlightArgb)
        i % 3 == 0 -> Color(PaletteColor.ORANGE.shadowArgb)
        else -> Color(PaletteColor.ORANGE.argb)
      }
      drawCircle(color = col, radius = if (i % 5 == 0) 3.8f else 2.2f, center = Offset(sx, sy))
    }
  }
}
