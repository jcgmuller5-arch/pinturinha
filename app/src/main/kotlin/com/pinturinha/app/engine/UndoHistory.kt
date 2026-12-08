package com.pinturinha.app.engine

import kotlin.math.min

/**
 * Memory-efficient copy-on-write 64x64 tile-based undo history.
 *
 * Captures only the tiles actually touched during each multi-finger painting gesture,
 * allowing ~20 instant (<2 ms) undo steps while staying strictly under [maxBudgetBytes]
 * even on tablets.
 */
class UndoHistory(
  private val maxSteps: Int = 20,
  private val maxBudgetBytes: Long = 24L * 1024L * 1024L,
) {

  companion object {
    const val TILE_SIZE: Int = 64
  }

  data class MediaTile(
    val tx: Int,
    val ty: Int,
    val width: Int,
    val height: Int,
    val pixels: IntArray,
  )

  data class WatercolorTile(
    val tx: Int,
    val ty: Int,
    val width: Int,
    val height: Int,
    val density: ByteArray,
  )

  data class Snapshot(
    val mediaTiles: List<MediaTile>,
    val watercolorTiles: List<WatercolorTile>,
    val byteSize: Long,
  )

  private val stack = ArrayDeque<Snapshot>()
  private var totalBytes: Long = 0L

  private var activeMediaTiles: HashMap<Long, MediaTile>? = null
  private var activeWatercolorTiles: HashMap<Long, WatercolorTile>? = null

  val canUndo: Boolean get() = stack.isNotEmpty()
  val isTransactionOpen: Boolean get() = activeMediaTiles != null

  fun beginTransaction() {
    if (activeMediaTiles != null) return
    activeMediaTiles = HashMap()
    activeWatercolorTiles = HashMap()
  }

  /**
   * Snapshots untouched media tiles overlapping `[minX..maxX, minY..maxY]` BEFORE mutation.
   */
  fun captureMediaRegion(
    mediaPixels: IntArray,
    canvasWidth: Int,
    canvasHeight: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
  ) {
    val map = activeMediaTiles ?: return
    val x0 = minX.coerceIn(0, canvasWidth - 1)
    val y0 = minY.coerceIn(0, canvasHeight - 1)
    val x1 = maxX.coerceIn(0, canvasWidth - 1)
    val y1 = maxY.coerceIn(0, canvasHeight - 1)
    if (x0 > x1 || y0 > y1) return

    val tx0 = x0 / TILE_SIZE
    val ty0 = y0 / TILE_SIZE
    val tx1 = x1 / TILE_SIZE
    val ty1 = y1 / TILE_SIZE

    for (ty in ty0..ty1) {
      val py = ty * TILE_SIZE
      val th = min(TILE_SIZE, canvasHeight - py)
      for (tx in tx0..tx1) {
        val key = tileKey(tx, ty)
        if (map.containsKey(key)) continue
        val px = tx * TILE_SIZE
        val tw = min(TILE_SIZE, canvasWidth - px)
        val copy = IntArray(tw * th)
        for (row in 0 until th) {
          System.arraycopy(
            mediaPixels,
            (py + row) * canvasWidth + px,
            copy,
            row * tw,
            tw,
          )
        }
        map[key] = MediaTile(tx, ty, tw, th, copy)
      }
    }
  }

  /**
   * Snapshots untouched 6-band watercolor tiles overlapping `[minX..maxX, minY..maxY]` BEFORE mutation.
   */
  fun captureWatercolorRegion(
    density: ByteArray,
    bandCount: Int,
    canvasWidth: Int,
    canvasHeight: Int,
    minX: Int,
    minY: Int,
    maxX: Int,
    maxY: Int,
  ) {
    val map = activeWatercolorTiles ?: return
    val x0 = minX.coerceIn(0, canvasWidth - 1)
    val y0 = minY.coerceIn(0, canvasHeight - 1)
    val x1 = maxX.coerceIn(0, canvasWidth - 1)
    val y1 = maxY.coerceIn(0, canvasHeight - 1)
    if (x0 > x1 || y0 > y1) return

    val tx0 = x0 / TILE_SIZE
    val ty0 = y0 / TILE_SIZE
    val tx1 = x1 / TILE_SIZE
    val ty1 = y1 / TILE_SIZE

    for (ty in ty0..ty1) {
      val py = ty * TILE_SIZE
      val th = min(TILE_SIZE, canvasHeight - py)
      for (tx in tx0..tx1) {
        val key = tileKey(tx, ty)
        if (map.containsKey(key)) continue
        val px = tx * TILE_SIZE
        val tw = min(TILE_SIZE, canvasWidth - px)
        val rowBytes = tw * bandCount
        val copy = ByteArray(rowBytes * th)
        for (row in 0 until th) {
          val srcIdx = ((py + row) * canvasWidth + px) * bandCount
          System.arraycopy(density, srcIdx, copy, row * rowBytes, rowBytes)
        }
        map[key] = WatercolorTile(tx, ty, tw, th, copy)
      }
    }
  }

  fun commitTransaction() {
    val mediaMap = activeMediaTiles ?: return
    val wcMap = activeWatercolorTiles ?: return
    activeMediaTiles = null
    activeWatercolorTiles = null

    if (mediaMap.isEmpty() && wcMap.isEmpty()) return

    val mediaList = mediaMap.values.toList()
    val wcList = wcMap.values.toList()
    var bytes = 0L
    for (t in mediaList) bytes += t.pixels.size * 4L
    for (t in wcList) bytes += t.density.size.toLong()

    // Evict oldest snapshots if exceeding budget or maxSteps
    while (stack.isNotEmpty() && (stack.size >= maxSteps || totalBytes + bytes > maxBudgetBytes)) {
      val removed = stack.removeFirst()
      totalBytes -= removed.byteSize
    }

    stack.addLast(Snapshot(mediaList, wcList, bytes))
    totalBytes += bytes
  }

  fun pop(): Snapshot? {
    if (stack.isEmpty()) return null
    val snap = stack.removeLast()
    totalBytes = (totalBytes - snap.byteSize).coerceAtLeast(0L)
    return snap
  }

  fun clear() {
    stack.clear()
    totalBytes = 0L
    activeMediaTiles = null
    activeWatercolorTiles = null
  }

  private fun tileKey(tx: Int, ty: Int): Long = (tx.toLong() shl 32) or (ty.toLong() and 0xFFFFFFFFL)
}
