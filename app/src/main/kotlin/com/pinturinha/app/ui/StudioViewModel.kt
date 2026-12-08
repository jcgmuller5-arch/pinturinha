package com.pinturinha.app.ui

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.pinturinha.app.data.ArtworkRepository
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.domain.model.StudioEffect
import com.pinturinha.app.domain.model.StudioUiState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Unidirectional Data Flow (UDF) ViewModel for the Pinturinha drawing studio.
 * Keeps UI state immutable and handles background gallery export & draft persistence.
 */
class StudioViewModel(
  private val repository: ArtworkRepository,
) : ViewModel() {

  private val _uiState = MutableStateFlow(StudioUiState())
  val uiState: StateFlow<StudioUiState> = _uiState.asStateFlow()

  private val _effects = MutableSharedFlow<StudioEffect>(extraBufferCapacity = 8)
  val effects: SharedFlow<StudioEffect> = _effects.asSharedFlow()

  fun selectBrush(brush: BrushType) {
    _uiState.update { it.copy(selectedBrush = brush) }
  }

  fun selectColor(color: PaletteColor) {
    _uiState.update { it.copy(selectedColor = color) }
  }

  fun toggleSound() {
    _uiState.update { it.copy(isSoundEnabled = !it.isSoundEnabled) }
  }

  fun toggleHaptics() {
    _uiState.update { it.copy(isHapticsEnabled = !it.isHapticsEnabled) }
  }

  fun onCanvasStateChanged(
    canUndo: Boolean,
    isCanvasEmpty: Boolean,
    activeFingerCount: Int,
  ) {
    _uiState.update { current ->
      if (
        current.canUndo == canUndo &&
        current.isCanvasEmpty == isCanvasEmpty &&
        current.activeFingerCount == activeFingerCount
      ) {
        current
      } else {
        current.copy(
          canUndo = canUndo,
          isCanvasEmpty = isCanvasEmpty,
          activeFingerCount = activeFingerCount,
        )
      }
    }
  }

  fun onQuickTapClear() {
    _effects.tryEmit(StudioEffect.HintHoldToClear)
  }

  fun onCanvasCleared(canUndo: Boolean) {
    _uiState.update { it.copy(canUndo = canUndo, isCanvasEmpty = true) }
    _effects.tryEmit(StudioEffect.CelebrateNewPaper)
    viewModelScope.launch {
      repository.saveDraft(null)
    }
  }

  fun saveArtwork(bitmapProvider: () -> Bitmap?) {
    if (_uiState.value.isSaving) return
    val snapshot = bitmapProvider() ?: return
    _uiState.update { it.copy(isSaving = true) }
    viewModelScope.launch {
      val result = try {
        repository.saveToGallery(snapshot)
      } finally {
        if (!snapshot.isRecycled) snapshot.recycle()
      }
      _uiState.update { it.copy(isSaving = false) }
      if (result.isSuccess) {
        _effects.tryEmit(StudioEffect.CelebrateSaved)
      } else {
        _effects.tryEmit(StudioEffect.SaveFailed)
      }
    }
  }

  fun saveDraftAsync(bitmapProvider: () -> Bitmap?) {
    val snapshot = bitmapProvider()
    viewModelScope.launch {
      try {
        repository.saveDraft(snapshot)
      } finally {
        if (snapshot != null && !snapshot.isRecycled) snapshot.recycle()
      }
    }
  }

  fun restoreDraft(onLoaded: (Bitmap) -> Unit) {
    viewModelScope.launch {
      val loaded = repository.loadDraft() ?: return@launch
      onLoaded(loaded)
      _uiState.update { it.copy(isCanvasEmpty = false) }
    }
  }

  companion object {
    fun factory(repository: ArtworkRepository): ViewModelProvider.Factory =
      object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
          return StudioViewModel(repository) as T
        }
      }
  }
}
