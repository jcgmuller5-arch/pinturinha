package com.pinturinha.app.engine

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import com.pinturinha.app.domain.input.PressureNormalizer
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.MotionAcousticSnapshot
import com.pinturinha.app.domain.model.NormalizedStrokePoint
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.domain.model.RawTouchSample
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Coordinates the multi-layer physical painting surface, simultaneous multi-touch strokes
 * (10+ fingers), pressure normalization, arc-length stamp interpolation, tumbling sand physics,
 * tile-based undo history, and clean export / draft restoration.
 *
 * Layer stack (bottom to top):
 * 1. Cold-press cotton art paper (`paperBitmap`)
 * 2. 6-band spectral watercolor layer (`watercolorLayer`) — realistic subtractive color overlap
 * 3. Textured media layer (`mediaBitmap`) — creamy gouache, toothy wax crayon, raised sparkling sand
 * 4. Transient falling loose sand particles (`sandParticles`)
 * 5. Soft multi-finger pressure halo rings under active fingertips
 */
class PaintingEngine(
  private val displayDensity: Float,
) {

  companion object {
    /** Caps internal working bitmap longest edge for crisp tablet fidelity & low RAM (~18 MB). */
    private const val MAX_CANVAS_DIMENSION = 1280
    private const val SAND_GRAVITY_PX_SEC2 = 420f
  }

  private data class ActivePointer(
    var lastX: Float,
    var lastY: Float,
    var lastPressure: Float,
    var lastDirection: Float,
    var velocityX: Float,
    var velocityY: Float,
    var residualDist: Float,
    var dabSeed: Int,
  )

  private val paperGen = PaperTextureGenerator()
  private val renderers = MediaBrushRenderers(paperGen.heightmap)
  private val undoHistory = UndoHistory()
  private val pressureNormalizer = PressureNormalizer(density = displayDensity)
  private val activePointers = HashMap<Int, ActivePointer>(12)
  private val sandParticles = ArrayList<SandParticle>(256)
  private val mediaDirty = DirtyRect()

  private var canvasWidth: Int = 0
  private var canvasHeight: Int = 0
  private var viewWidth: Float = 1f
  private var viewHeight: Float = 1f
  private var canvasScale: Float = 1f

  private var paperBitmap: Bitmap? = null
  private var watercolorLayer: WatercolorLayer? = null
  private var mediaBitmap: Bitmap? = null
  private var mediaPixels: IntArray = IntArray(0)
  private var hasMediaPaint: Boolean = false

  private var pendingDraftBitmap: Bitmap? = null
  private var lastParticleUpdateNanos: Long = 0L

  private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
  private val particlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val haloStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
  private val haloFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
  private val srcRect = Rect()
  private val dstRectF = RectF()

  var currentBrush: BrushType = BrushType.CRAYON
    set(value) {
      if (field != value) {
        commitPendingWatercolorIfIdle()
        field = value
      }
    }

  var currentColor: PaletteColor = PaletteColor.RED
    set(value) {
      if (field != value) {
        commitPendingWatercolorIfIdle()
        field = value
      }
    }

  val isReady: Boolean get() = canvasWidth > 0 && canvasHeight > 0
  val canUndo: Boolean get() = undoHistory.canUndo
  val activeFingerCount: Int get() = activePointers.size
  val hasActiveParticles: Boolean get() = sandParticles.isNotEmpty()
  val isCanvasEmpty: Boolean
    get() = !hasMediaPaint && (watercolorLayer?.hasAnyPigment != true)

  /**
   * Ensures offscreen buffers exist for the given view dimensions.
   * Preserves existing artwork cleanly if the tablet/phone rotates or enters split-screen.
   */
  fun onSurfaceSizeChanged(viewW: Int, viewH: Int) {
    if (viewW <= 0 || viewH <= 0) return
    viewWidth = viewW.toFloat()
    viewHeight = viewH.toFloat()

    val longEdge = max(viewW, viewH)
    val scale = if (longEdge > MAX_CANVAS_DIMENSION) {
      MAX_CANVAS_DIMENSION.toFloat() / longEdge
    } else {
      1f
    }
    val targetW = (viewW * scale).roundToInt().coerceAtLeast(64)
    val targetH = (viewH * scale).roundToInt().coerceAtLeast(64)
    canvasScale = targetW.toFloat() / viewW.toFloat()

    if (targetW == canvasWidth && targetH == canvasHeight && isReady) return

    val prevWc = watercolorLayer
    val prevMedia = mediaBitmap
    val prevPaper = paperBitmap
    val hadMedia = hasMediaPaint

    val newPaper = paperGen.createPaperBitmap(targetW, targetH)
    val newWc = WatercolorLayer(targetW, targetH, paperGen.heightmap)
    val newMediaPixels = IntArray(targetW * targetH)
    val newMediaBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)

    // Preserve existing drawing centered on resize/rotation
    if (prevWc != null && prevWc.hasAnyPigment) {
      prevWc.copyCenteredTo(newWc)
    }
    if (prevMedia != null && hadMedia && !prevMedia.isRecycled) {
      copyBitmapCentered(prevMedia, newMediaBitmap)
      newMediaBitmap.getPixels(newMediaPixels, 0, targetW, 0, 0, targetW, targetH)
    }

    // Apply any restored draft bitmap on initial launch
    pendingDraftBitmap?.let { draft ->
      if (!draft.isRecycled) {
        copyBitmapCentered(draft, newMediaBitmap)
        newMediaBitmap.getPixels(newMediaPixels, 0, targetW, 0, 0, targetW, targetH)
        hasMediaPaint = true
        draft.recycle()
      }
      pendingDraftBitmap = null
    }

    prevWc?.recycle()
    if (prevMedia != null && !prevMedia.isRecycled) prevMedia.recycle()
    if (prevPaper != null && !prevPaper.isRecycled) prevPaper.recycle()

    canvasWidth = targetW
    canvasHeight = targetH
    paperBitmap = newPaper
    watercolorLayer = newWc
    mediaBitmap = newMediaBitmap
    mediaPixels = newMediaPixels
    undoHistory.clear()
    activePointers.clear()
    pressureNormalizer.clear()
    sandParticles.clear()
  }

  /** Queues or immediately loads a saved draft bitmap (called on cold start restore). */
  fun loadDraftBitmap(bitmap: Bitmap) {
    if (!isReady) {
      pendingDraftBitmap?.recycle()
      pendingDraftBitmap = bitmap
      return
    }
    val mb = mediaBitmap ?: return
    copyBitmapCentered(bitmap, mb)
    mb.getPixels(mediaPixels, 0, canvasWidth, 0, 0, canvasWidth, canvasHeight)
    hasMediaPaint = true
    if (!bitmap.isRecycled) bitmap.recycle()
  }

  fun onPointerDown(raw: RawTouchSample): NormalizedStrokePoint {
    val norm = pressureNormalizer.onPointerDown(raw)
    if (!isReady) return norm

    if (!undoHistory.isTransactionOpen) {
      undoHistory.beginTransaction()
    }

    val cx = raw.x * canvasScale
    val cy = raw.y * canvasScale
    val seed = (raw.pointerId * 2654435761L xor raw.timestampNanos).toInt()
    val ptr = ActivePointer(
      lastX = cx,
      lastY = cy,
      lastPressure = norm.pressure,
      lastDirection = 0f,
      velocityX = 0f,
      velocityY = 0f,
      residualDist = 0f,
      dabSeed = seed,
    )
    activePointers[raw.pointerId] = ptr

    mediaDirty.reset()
    stampSingle(
      cx = cx,
      cy = cy,
      pressure = norm.pressure,
      directionRad = 0f,
      vx = 0f,
      vy = 0f,
      seed = seed,
    )
    flushMediaDirty()
    return norm
  }

  /**
   * Processes one or more ordered samples (including historical sub-frame points)
   * for a single pointer move, performing smooth arc-length interpolation.
   */
  fun onPointerMoveSamples(samples: List<RawTouchSample>): NormalizedStrokePoint? {
    if (samples.isEmpty() || !isReady) return null
    mediaDirty.reset()
    var lastNorm: NormalizedStrokePoint? = null

    for (raw in samples) {
      val norm = pressureNormalizer.onPointerMove(raw)
      lastNorm = norm
      val ptr = activePointers[raw.pointerId] ?: continue

      val tx = raw.x * canvasScale
      val ty = raw.y * canvasScale
      val dx = tx - ptr.lastX
      val dy = ty - ptr.lastY
      val segDist = hypot(dx, dy)
      if (segDist < 0.25f) continue

      val dir = atan2(dy, dx)
      val speedCanvas = norm.velocityPxPerSec * canvasScale
      val vx = (dx / segDist) * speedCanvas
      val vy = (dy / segDist) * speedCanvas
      ptr.velocityX = ptr.velocityX * 0.55f + vx * 0.45f
      ptr.velocityY = ptr.velocityY * 0.55f + vy * 0.45f

      val avgPressure = (ptr.lastPressure + norm.pressure) * 0.5f
      val radius = currentBrush.radiusPx(avgPressure, displayDensity * canvasScale)
      val step = (radius * currentBrush.spacingFraction).coerceAtLeast(1.8f)

      var walked = step - ptr.residualDist
      while (walked <= segDist) {
        val t = (walked / segDist).coerceIn(0f, 1f)
        val sx = ptr.lastX + dx * t
        val sy = ptr.lastY + dy * t
        val sp = ptr.lastPressure + (norm.pressure - ptr.lastPressure) * t
        ptr.dabSeed = ptr.dabSeed * 1664525 + 1013904223
        stampSingle(
          cx = sx,
          cy = sy,
          pressure = sp,
          directionRad = dir,
          vx = ptr.velocityX,
          vy = ptr.velocityY,
          seed = ptr.dabSeed,
        )
        walked += step
      }
      ptr.residualDist = (segDist - (walked - step)).coerceIn(0f, step)
      ptr.lastX = tx
      ptr.lastY = ty
      ptr.lastPressure = norm.pressure
      ptr.lastDirection = dir
    }

    flushMediaDirty()
    return lastNorm
  }

  fun onPointerUp(pointerId: Int) {
    activePointers.remove(pointerId)
    pressureNormalizer.onPointerUp(pointerId)

    if (activePointers.isEmpty()) {
      watercolorLayer?.commitActiveStroke(undoHistory)
      undoHistory.commitTransaction()
    }
  }

  fun cancelAllPointers() {
    activePointers.clear()
    pressureNormalizer.clear()
    watercolorLayer?.commitActiveStroke(undoHistory)
    undoHistory.commitTransaction()
  }

  /**
   * Builds a lock-free acoustic state snapshot from the latest move/down deltas
   * to drive continuous velocity- and pressure-reactive brush sound synthesis.
   */
  fun buildAcousticSnapshot(
    movedDistDp: Float,
    maxSpeedDpPerSec: Float,
    reversalAccent: Float,
    touchDownAccent: Float,
  ): MotionAcousticSnapshot {
    var maxP = 0f
    for (p in activePointers.values) {
      if (p.lastPressure > maxP) maxP = p.lastPressure
    }
    val speedNorm = (maxSpeedDpPerSec / 950f).coerceIn(0f, 1.35f)
    return MotionAcousticSnapshot(
      brush = currentBrush,
      activePointerCount = activePointers.size,
      speedNorm = speedNorm,
      pressureNorm = maxP.coerceIn(0f, 1f),
      distanceIncrementDp = movedDistDp,
      reversalAccent = reversalAccent.coerceIn(0f, 1f),
      touchDownAccent = touchDownAccent.coerceIn(0f, 1f),
    )
  }

  /** Advances falling loose sand particle physics; returns true if another frame should render. */
  fun stepParticles(nowNanos: Long): Boolean {
    if (sandParticles.isEmpty() || !isReady) {
      lastParticleUpdateNanos = nowNanos
      return false
    }
    val dt = if (lastParticleUpdateNanos == 0L) {
      0.016f
    } else {
      ((nowNanos - lastParticleUpdateNanos) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
    }
    lastParticleUpdateNanos = nowNanos

    mediaDirty.reset()
    val iter = sandParticles.iterator()
    while (iter.hasNext()) {
      val p = iter.next()
      p.lifeSec += dt
      p.vy += SAND_GRAVITY_PX_SEC2 * dt
      p.vx *= 0.96f
      p.x += p.vx * dt
      p.y += p.vy * dt

      if (p.lifeSec >= p.maxLifeSec || p.y >= canvasHeight || p.x < 0f || p.x >= canvasWidth) {
        if (
          p.settlesOnEnd &&
          undoHistory.isTransactionOpen &&
          p.x in 1f..(canvasWidth - 2f) &&
          p.y in 1f..(canvasHeight - 2f)
        ) {
          val gx = p.x.roundToInt()
          val gy = p.y.roundToInt()
          undoHistory.captureMediaRegion(mediaPixels, canvasWidth, canvasHeight, gx, gy, gx + 1, gy)
          renderers.settleSandGrain(mediaPixels, canvasWidth, canvasHeight, p.x, p.y, p.argb, mediaDirty)
        }
        iter.remove()
      }
    }
    flushMediaDirty()
    return sandParticles.isNotEmpty()
  }

  /** Renders all layers and playful active-finger pressure rings onto the view's hardware [canvas]. */
  fun drawToCanvas(canvas: Canvas, viewW: Int, viewH: Int) {
    if (!isReady) return
    srcRect.set(0, 0, canvasWidth, canvasHeight)
    dstRectF.set(0f, 0f, viewW.toFloat(), viewH.toFloat())

    paperBitmap?.let { if (!it.isRecycled) canvas.drawBitmap(it, srcRect, dstRectF, bitmapPaint) }
    watercolorLayer?.displayBitmap?.let {
      if (!it.isRecycled) canvas.drawBitmap(it, srcRect, dstRectF, bitmapPaint)
    }
    mediaBitmap?.let { if (!it.isRecycled) canvas.drawBitmap(it, srcRect, dstRectF, bitmapPaint) }

    val invScale = 1f / canvasScale.coerceAtLeast(0.01f)

    // Loose sparkling sand particles tumbling down from active strokes
    for (i in 0 until sandParticles.size) {
      val p = sandParticles[i]
      val fade = (1f - (p.lifeSec / p.maxLifeSec)).coerceIn(0f, 1f)
      val alpha = (fade * 235f).roundToInt().coerceIn(0, 255)
      particlePaint.color = (alpha shl 24) or (p.argb and 0x00FFFFFF)
      canvas.drawCircle(p.x * invScale, p.y * invScale, p.radiusPx * invScale, particlePaint)
    }

    // Playful multi-finger tactile pressure indicator rings
    if (activePointers.isNotEmpty()) {
      val rgb = currentColor.argb and 0x00FFFFFF
      haloStrokePaint.strokeWidth = 2.6f * displayDensity
      for (ptr in activePointers.values) {
        val rView = currentBrush.radiusPx(ptr.lastPressure, displayDensity) * 1.18f
        val vx = ptr.lastX * invScale
        val vy = ptr.lastY * invScale
        val ringAlpha = (72 + (ptr.lastPressure * 88f).roundToInt()).coerceIn(60, 175)
        haloFillPaint.color = ((ringAlpha / 5) shl 24) or rgb
        canvas.drawCircle(vx, vy, rView, haloFillPaint)
        haloStrokePaint.color = (ringAlpha shl 24) or rgb
        canvas.drawCircle(vx, vy, rView, haloStrokePaint)
      }
    }
  }

  /** Reverts the most recent multi-finger stroke or clear action. */
  fun undo(): Boolean {
    if (!isReady) return false
    cancelAllPointers()
    val snap = undoHistory.pop() ?: return false

    val mb = mediaBitmap
    if (mb != null && snap.mediaTiles.isNotEmpty()) {
      for (tile in snap.mediaTiles) {
        val px = tile.tx * UndoHistory.TILE_SIZE
        val py = tile.ty * UndoHistory.TILE_SIZE
        for (row in 0 until tile.height) {
          System.arraycopy(
            tile.pixels,
            row * tile.width,
            mediaPixels,
            (py + row) * canvasWidth + px,
            tile.width,
          )
        }
        mb.setPixels(mediaPixels, py * canvasWidth + px, canvasWidth, px, py, tile.width, tile.height)
      }
      recomputeHasMediaPaint()
    }

    if (snap.watercolorTiles.isNotEmpty()) {
      watercolorLayer?.restoreTiles(snap.watercolorTiles)
    }
    sandParticles.clear()
    return true
  }

  /** Clears the sheet to fresh cotton paper (undoable in case of accidental clear!). */
  fun clearCanvas(): Boolean {
    if (!isReady || isCanvasEmpty) return false
    cancelAllPointers()
    undoHistory.beginTransaction()
    if (hasMediaPaint) {
      undoHistory.captureMediaRegion(
        mediaPixels = mediaPixels,
        canvasWidth = canvasWidth,
        canvasHeight = canvasHeight,
        minX = 0,
        minY = 0,
        maxX = canvasWidth - 1,
        maxY = canvasHeight - 1,
      )
      mediaPixels.fill(0)
      mediaBitmap?.eraseColor(0)
      hasMediaPaint = false
    }
    watercolorLayer?.clearAll(undoHistory)
    undoHistory.commitTransaction()
    sandParticles.clear()
    return true
  }

  /** Renders a flattened opaque bitmap (paper + watercolor + media) for gallery PNG export. */
  fun exportCompositeBitmap(): Bitmap? {
    if (!isReady) return null
    watercolorLayer?.commitActiveStroke(undoHistory)
    val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    paperBitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    watercolorLayer?.displayBitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    mediaBitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    return out
  }

  /** Renders a transparent artwork-only bitmap (watercolor + media) for lossless draft restore. */
  fun exportArtworkOverlayBitmap(): Bitmap? {
    if (!isReady || isCanvasEmpty) return null
    watercolorLayer?.commitActiveStroke(undoHistory)
    val out = Bitmap.createBitmap(canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
    val c = Canvas(out)
    watercolorLayer?.displayBitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    mediaBitmap?.let { c.drawBitmap(it, 0f, 0f, null) }
    return out
  }

  fun release() {
    activePointers.clear()
    sandParticles.clear()
    undoHistory.clear()
    watercolorLayer?.recycle()
    watercolorLayer = null
    mediaBitmap?.let { if (!it.isRecycled) it.recycle() }
    mediaBitmap = null
    paperBitmap?.let { if (!it.isRecycled) it.recycle() }
    paperBitmap = null
    pendingDraftBitmap?.let { if (!it.isRecycled) it.recycle() }
    pendingDraftBitmap = null
  }

  private fun stampSingle(
    cx: Float,
    cy: Float,
    pressure: Float,
    directionRad: Float,
    vx: Float,
    vy: Float,
    seed: Int,
  ) {
    val scaledDensity = displayDensity * canvasScale
    val radius = currentBrush.radiusPx(pressure, scaledDensity)

    when (currentBrush) {
      BrushType.WATERCOLOR -> {
        watercolorLayer?.stampDab(
          cx = cx,
          cy = cy,
          radius = radius,
          pressure = pressure,
          color = currentColor,
          seed = seed,
          undoHistory = undoHistory,
        )
      }
      BrushType.GOUACHE -> {
        hasMediaPaint = true
        renderers.stampGouache(
          pixels = mediaPixels,
          width = canvasWidth,
          height = canvasHeight,
          cx = cx,
          cy = cy,
          radius = radius,
          pressure = pressure,
          directionRad = directionRad,
          color = currentColor,
          undoHistory = undoHistory,
          dirty = mediaDirty,
        )
      }
      BrushType.CRAYON -> {
        hasMediaPaint = true
        renderers.stampCrayon(
          pixels = mediaPixels,
          width = canvasWidth,
          height = canvasHeight,
          cx = cx,
          cy = cy,
          radius = radius,
          pressure = pressure,
          directionRad = directionRad,
          color = currentColor,
          undoHistory = undoHistory,
          dirty = mediaDirty,
        )
      }
      BrushType.SAND -> {
        hasMediaPaint = true
        renderers.stampSand(
          pixels = mediaPixels,
          width = canvasWidth,
          height = canvasHeight,
          cx = cx,
          cy = cy,
          radius = radius,
          pressure = pressure,
          velocityX = vx,
          velocityY = vy,
          color = currentColor,
          undoHistory = undoHistory,
          dirty = mediaDirty,
          particlesOut = sandParticles,
        )
      }
    }
  }

  private fun flushMediaDirty() {
    if (!mediaDirty.isValid) return
    val mb = mediaBitmap ?: return
    val x0 = mediaDirty.minX.coerceIn(0, canvasWidth - 1)
    val y0 = mediaDirty.minY.coerceIn(0, canvasHeight - 1)
    val x1 = mediaDirty.maxX.coerceIn(0, canvasWidth - 1)
    val y1 = mediaDirty.maxY.coerceIn(0, canvasHeight - 1)
    val w = x1 - x0 + 1
    val h = y1 - y0 + 1
    if (w > 0 && h > 0) {
      mb.setPixels(mediaPixels, y0 * canvasWidth + x0, canvasWidth, x0, y0, w, h)
    }
    mediaDirty.reset()
  }

  private fun commitPendingWatercolorIfIdle() {
    if (activePointers.isEmpty()) {
      watercolorLayer?.commitActiveStroke(undoHistory)
      undoHistory.commitTransaction()
    }
  }

  private fun recomputeHasMediaPaint() {
    for (p in mediaPixels) {
      if ((p ushr 24) != 0) {
        hasMediaPaint = true
        return
      }
    }
    hasMediaPaint = false
  }

  private fun copyBitmapCentered(src: Bitmap, dst: Bitmap) {
    val scale = min(dst.width.toFloat() / src.width, dst.height.toFloat() / src.height)
    val sw = src.width * scale
    val sh = src.height * scale
    val left = (dst.width - sw) * 0.5f
    val top = (dst.height - sh) * 0.5f
    val c = Canvas(dst)
    c.drawBitmap(
      src,
      Rect(0, 0, src.width, src.height),
      RectF(left, top, left + sw, top + sh),
      bitmapPaint,
    )
  }
}
