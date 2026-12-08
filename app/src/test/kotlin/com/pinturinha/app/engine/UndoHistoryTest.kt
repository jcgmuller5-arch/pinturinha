package com.pinturinha.app.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UndoHistoryTest {

  @Test
  fun capturesOnlyTouchedTilesAndRestoresOriginalPixels() {
    val w = 200
    val h = 200
    val pixels = IntArray(w * h) { 0x11223344 }
    val history = UndoHistory(maxSteps = 5)

    history.beginTransaction()
    history.captureMediaRegion(pixels, w, h, 10, 10, 40, 40)
    // Mutate pixel inside tile (0,0)
    pixels[15 * w + 15] = 0xFFE62E2D.toInt()
    // Second capture of the SAME tile in the same gesture must NOT overwrite the pre-stroke backup
    history.captureMediaRegion(pixels, w, h, 12, 12, 30, 30)
    pixels[15 * w + 15] = 0xFF1976F3.toInt()
    history.commitTransaction()

    assertTrue(history.canUndo)
    val snap = history.pop()
    assertNotNull(snap)
    assertEquals(1, snap!!.mediaTiles.size)
    val tile = snap.mediaTiles.first()
    assertEquals(0x11223344, tile.pixels[15 * tile.width + 15])
    assertFalse(history.canUndo)
  }

  @Test
  fun enforcesMaxStepsEvictingOldest() {
    val w = 128
    val h = 128
    val pixels = IntArray(w * h)
    val history = UndoHistory(maxSteps = 3)

    for (step in 1..5) {
      history.beginTransaction()
      history.captureMediaRegion(pixels, w, h, 0, 0, 10, 10)
      pixels[0] = step
      history.commitTransaction()
    }

    val popped = mutableListOf<Int>()
    while (history.canUndo) {
      popped.add(history.pop()!!.mediaTiles.first().pixels[0])
    }
    assertEquals(listOf(4, 3, 2), popped)
  }
}
