package com.pinturinha.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.domain.model.StudioUiState
import com.pinturinha.app.engine.AudioTrackOutput
import com.pinturinha.app.engine.BrushHapticsEngine
import com.pinturinha.app.engine.PaintingEngine
import com.pinturinha.app.ui.components.BrushDock
import com.pinturinha.app.ui.components.CelebrationKind
import com.pinturinha.app.ui.components.CelebrationOverlay
import com.pinturinha.app.ui.components.ColorPaletteDock
import com.pinturinha.app.ui.components.PaintingCanvas
import com.pinturinha.app.ui.components.PaintingSurfaceView
import com.pinturinha.app.ui.components.StudioUtilityBar
import com.pinturinha.app.ui.theme.DeskCreamBottom
import com.pinturinha.app.ui.theme.DeskCreamTop
import com.pinturinha.app.ui.theme.PaperBase
import com.pinturinha.app.ui.theme.PinturinhaTheme
import com.pinturinha.app.ui.theme.TrayBorder

/**
 * Full-bleed, reading-free, toddler-friendly (3+ years) art desk screen.
 *
 * Adapts smoothly across:
 * - **Tablets & Landscape phones**: Giant cotton sheet in the center, vertical illustrated
 *   4-brush dock along the left edge, 8 chunky rainbow + black paint pots along the bottom,
 *   and calm hold-safe utility controls tucked at the top-right.
 * - **Portrait phones & vertical tablets**: Top utility bar, giant cotton sheet filling the center,
 *   and a cozy bottom two-tier art tray (automatically switching to 2x4 oversized paint blobs on
 *   narrow phones so young fingers never hit cramped targets).
 */
@Composable
fun StudioScreen(
  uiState: StudioUiState,
  engine: PaintingEngine?,
  audioOutput: AudioTrackOutput?,
  hapticsEngine: BrushHapticsEngine?,
  celebrationKind: CelebrationKind?,
  celebrationKey: Int,
  wiggleClearKey: Int,
  onSurfaceViewReady: (PaintingSurfaceView) -> Unit,
  onSelectBrush: (BrushType) -> Unit,
  onSelectColor: (PaletteColor) -> Unit,
  onUndo: () -> Unit,
  onClearHoldTick: (Float) -> Unit,
  onClearQuickTap: () -> Unit,
  onClearConfirmed: () -> Unit,
  onSave: () -> Unit,
  onToggleSound: () -> Unit,
  onToggleHaptics: () -> Unit,
  onCanvasStateChanged: (canUndo: Boolean, isEmpty: Boolean, activeFingers: Int) -> Unit,
  onCelebrationFinished: () -> Unit,
  modifier: Modifier = Modifier,
) {
  // Subtle calm dimming of toolbars while the child's fingers are actively painting
  val chromeAlpha by animateFloatAsState(
    targetValue = if (uiState.activeFingerCount > 0) 0.84f else 1f,
    animationSpec = tween(durationMillis = 160),
    label = "chromeAlpha",
  )

  val deskBackground = Brush.verticalGradient(
    colors = listOf(DeskCreamTop, DeskCreamBottom),
  )

  BoxWithConstraints(
    modifier = modifier
      .fillMaxSize()
      .background(deskBackground)
      .safeDrawingPadding(),
  ) {
    val isLandscape = maxWidth > maxHeight
    val isTablet = minOf(maxWidth, maxHeight) >= 560.dp

    if (isLandscape) {
      val brushSlotSize = when {
        isTablet -> 78.dp
        maxHeight >= 420.dp -> 62.dp
        else -> ((maxHeight - 108.dp) / 4f).coerceIn(46.dp, 58.dp)
      }
      val swatchSize = when {
        isTablet -> 62.dp
        maxWidth >= 760.dp -> 52.dp
        else -> ((maxWidth - 190.dp) / 8.8f).coerceIn(40.dp, 50.dp)
      }
      val utilSize = if (isTablet) 54.dp else 44.dp

      Row(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = if (isTablet) 14.dp else 8.dp, vertical = if (isTablet) 12.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        // Left vertical 4-brush dock peeking right toward the sheet
        BrushDock(
          selectedBrush = uiState.selectedBrush,
          selectedColor = uiState.selectedColor,
          isVertical = true,
          itemSize = brushSlotSize,
          onSelectBrush = onSelectBrush,
          modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
        )

        Spacer(modifier = Modifier.width(if (isTablet) 14.dp else 8.dp))

        // Main drawing column: full cotton paper + bottom rainbow paint pot dock
        Column(
          modifier = Modifier
            .weight(1f)
            .fillMaxHeight(),
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Box(
            modifier = Modifier
              .weight(1f)
              .fillMaxWidth(),
          ) {
            PaperSheetFrame(
              cornerDp = if (isTablet) 28.dp else 20.dp,
              modifier = Modifier.fillMaxSize(),
            ) {
              PaintingCanvas(
                selectedBrush = uiState.selectedBrush,
                selectedColor = uiState.selectedColor,
                engine = engine,
                audioOutput = audioOutput,
                hapticsEngine = hapticsEngine,
                onSurfaceViewReady = onSurfaceViewReady,
                onCanvasStateChanged = onCanvasStateChanged,
                modifier = Modifier.fillMaxSize(),
              )
            }

            // Calm floating top-right utility bar
            StudioUtilityBar(
              canUndo = uiState.canUndo,
              isCanvasEmpty = uiState.isCanvasEmpty,
              isSaving = uiState.isSaving,
              isSoundEnabled = uiState.isSoundEnabled,
              isHapticsEnabled = uiState.isHapticsEnabled,
              wiggleClearKey = wiggleClearKey,
              buttonSize = utilSize,
              onUndo = onUndo,
              onClearHoldTick = onClearHoldTick,
              onClearQuickTap = onClearQuickTap,
              onClearConfirmed = onClearConfirmed,
              onSave = onSave,
              onToggleSound = onToggleSound,
              onToggleHaptics = onToggleHaptics,
              modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 8.dp, end = 10.dp)
                .graphicsLayer { alpha = chromeAlpha },
            )
          }

          Spacer(modifier = Modifier.height(if (isTablet) 10.dp else 6.dp))

          // Bottom centered 8-color rainbow + black paint pots
          ColorPaletteDock(
            selectedColor = uiState.selectedColor,
            swatchSize = swatchSize,
            twoRows = false,
            onSelectColor = onSelectColor,
            modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
          )
        }
      }
    } else {
      // Portrait layout (phones & vertical tablets)
      val useTwoColorRows = maxWidth < 480.dp
      val brushSlotSize = when {
        isTablet -> 76.dp
        maxWidth >= 400.dp -> 68.dp
        else -> 60.dp
      }
      val swatchSize = when {
        isTablet -> 58.dp
        useTwoColorRows -> ((maxWidth - 92.dp) / 4f).coerceIn(48.dp, 60.dp)
        else -> ((maxWidth - 96.dp) / 8f).coerceIn(44.dp, 56.dp)
      }
      val utilSize = if (isTablet) 52.dp else 46.dp

      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = if (isTablet) 14.dp else 8.dp, vertical = if (isTablet) 10.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // Top utility bar
        StudioUtilityBar(
          canUndo = uiState.canUndo,
          isCanvasEmpty = uiState.isCanvasEmpty,
          isSaving = uiState.isSaving,
          isSoundEnabled = uiState.isSoundEnabled,
          isHapticsEnabled = uiState.isHapticsEnabled,
          wiggleClearKey = wiggleClearKey,
          buttonSize = utilSize,
          onUndo = onUndo,
          onClearHoldTick = onClearHoldTick,
          onClearQuickTap = onClearQuickTap,
          onClearConfirmed = onClearConfirmed,
          onSave = onSave,
          onToggleSound = onToggleSound,
          onToggleHaptics = onToggleHaptics,
          modifier = Modifier
            .padding(bottom = 6.dp)
            .graphicsLayer { alpha = chromeAlpha },
        )

        // Giant rounded cotton paper sheet
        PaperSheetFrame(
          cornerDp = if (isTablet) 26.dp else 22.dp,
          modifier = Modifier
            .weight(1f)
            .fillMaxWidth(),
        ) {
          PaintingCanvas(
            selectedBrush = uiState.selectedBrush,
            selectedColor = uiState.selectedColor,
            engine = engine,
            audioOutput = audioOutput,
            hapticsEngine = hapticsEngine,
            onSurfaceViewReady = onSurfaceViewReady,
            onCanvasStateChanged = onCanvasStateChanged,
            modifier = Modifier.fillMaxSize(),
          )
        }

        Spacer(modifier = Modifier.height(8.dp))

        // Bottom cozy two-tier art dock: 4 brushes on top, 8 rainbow + black blobs below
        Column(
          verticalArrangement = Arrangement.spacedBy(8.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier.graphicsLayer { alpha = chromeAlpha },
        ) {
          BrushDock(
            selectedBrush = uiState.selectedBrush,
            selectedColor = uiState.selectedColor,
            isVertical = false,
            itemSize = brushSlotSize,
            onSelectBrush = onSelectBrush,
          )
          ColorPaletteDock(
            selectedColor = uiState.selectedColor,
            swatchSize = swatchSize,
            twoRows = useTwoColorRows,
            onSelectColor = onSelectColor,
          )
        }
      }
    }

    // Celebratory rainbow star & confetti overlay on save / fresh paper
    CelebrationOverlay(
      kind = celebrationKind,
      triggerKey = celebrationKey,
      onFinished = onCelebrationFinished,
    )
  }
}

@Composable
private fun PaperSheetFrame(
  cornerDp: androidx.compose.ui.unit.Dp,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(cornerDp),
    color = PaperBase,
    shadowElevation = 10.dp,
    border = BorderStroke(1.5.dp, TrayBorder.copy(alpha = 0.85f)),
  ) {
    Box(modifier = Modifier.fillMaxSize().background(Color.Transparent)) {
      content()
    }
  }
}

@Preview(
  name = "Tablet Landscape (Galaxy Tab)",
  widthDp = 1138,
  heightDp = 712,
  showBackground = true,
)
@Composable
fun StudioScreenTabletPreview() {
  PinturinhaTheme {
    StudioScreen(
      uiState = StudioUiState(
        selectedBrush = BrushType.CRAYON,
        selectedColor = PaletteColor.VIOLET,
        canUndo = true,
        isCanvasEmpty = false,
      ),
      engine = null,
      audioOutput = null,
      hapticsEngine = null,
      celebrationKind = null,
      celebrationKey = 0,
      wiggleClearKey = 0,
      onSurfaceViewReady = {},
      onSelectBrush = {},
      onSelectColor = {},
      onUndo = {},
      onClearHoldTick = {},
      onClearQuickTap = {},
      onClearConfirmed = {},
      onSave = {},
      onToggleSound = {},
      onToggleHaptics = {},
      onCanvasStateChanged = { _, _, _ -> },
      onCelebrationFinished = {},
    )
  }
}

@Preview(
  name = "Phone Portrait",
  widthDp = 412,
  heightDp = 915,
  showBackground = true,
)
@Composable
fun StudioScreenPhonePreview() {
  PinturinhaTheme {
    StudioScreen(
      uiState = StudioUiState(
        selectedBrush = BrushType.WATERCOLOR,
        selectedColor = PaletteColor.BLUE,
        canUndo = true,
        isCanvasEmpty = false,
      ),
      engine = null,
      audioOutput = null,
      hapticsEngine = null,
      celebrationKind = null,
      celebrationKey = 0,
      wiggleClearKey = 0,
      onSurfaceViewReady = {},
      onSelectBrush = {},
      onSelectColor = {},
      onUndo = {},
      onClearHoldTick = {},
      onClearQuickTap = {},
      onClearConfirmed = {},
      onSave = {},
      onToggleSound = {},
      onToggleHaptics = {},
      onCanvasStateChanged = { _, _, _ -> },
      onCelebrationFinished = {},
    )
  }
}
