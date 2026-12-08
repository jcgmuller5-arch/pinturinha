package com.pinturinha.app.ui

import android.graphics.Bitmap
import com.pinturinha.app.data.ArtworkRepository
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.domain.model.StudioEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class StudioViewModelTest {

  private val dispatcher = StandardTestDispatcher()

  private class FakeArtworkRepository : ArtworkRepository {
    var draftCleared = false
    override suspend fun saveToGallery(bitmap: Bitmap): Result<String> = Result.success("ok.png")
    override suspend fun saveDraft(bitmap: Bitmap?) {
      if (bitmap == null) draftCleared = true
    }
    override suspend fun loadDraft(): Bitmap? = null
  }

  @Before
  fun setUp() {
    Dispatchers.setMain(dispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun selectsBrushesColorsAndSensoryToggles() {
    val vm = StudioViewModel(FakeArtworkRepository())
    assertEquals(BrushType.CRAYON, vm.uiState.value.selectedBrush)
    assertEquals(PaletteColor.RED, vm.uiState.value.selectedColor)
    assertTrue(vm.uiState.value.isSoundEnabled)
    assertTrue(vm.uiState.value.isHapticsEnabled)

    vm.selectBrush(BrushType.WATERCOLOR)
    vm.selectColor(PaletteColor.INDIGO)
    vm.toggleSound()
    vm.toggleHaptics()

    val state = vm.uiState.value
    assertEquals(BrushType.WATERCOLOR, state.selectedBrush)
    assertEquals(PaletteColor.INDIGO, state.selectedColor)
    assertFalse(state.isSoundEnabled)
    assertFalse(state.isHapticsEnabled)
  }

  @Test
  fun quickTapClearEmitsHoldHintAndConfirmedClearEmitsCelebration() = runTest {
    val repo = FakeArtworkRepository()
    val vm = StudioViewModel(repo)

    var received: StudioEffect? = null
    val hintJob = launch { received = vm.effects.first() }
    advanceUntilIdle()
    vm.onQuickTapClear()
    advanceUntilIdle()
    hintJob.join()
    assertEquals(StudioEffect.HintHoldToClear, received)

    val clearJob = launch { received = vm.effects.first() }
    advanceUntilIdle()
    vm.onCanvasCleared(canUndo = true)
    advanceUntilIdle()
    clearJob.join()
    assertEquals(StudioEffect.CelebrateNewPaper, received)
    assertTrue(vm.uiState.value.isCanvasEmpty)
    assertTrue(vm.uiState.value.canUndo)
    assertTrue(repo.draftCleared)
  }
}
