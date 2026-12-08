package com.pinturinha.app.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pinturinha.app.R
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.ui.theme.TrayBorder
import com.pinturinha.app.ui.theme.TraySurface

/**
 * Tactile wooden-cream tray holding the 4 physical brushes:
 * **Guache**, **Aquarela**, **Areia**, and **Giz de Cera**.
 *
 * Selected brush springs outward toward the paper with a joyful tilt and soft pastel halo.
 */
@Composable
fun BrushDock(
  selectedBrush: BrushType,
  selectedColor: PaletteColor,
  isVertical: Boolean,
  itemSize: Dp,
  onSelectBrush: (BrushType) -> Unit,
  modifier: Modifier = Modifier,
) {
  val shape = RoundedCornerShape(30.dp)
  val orderedBrushes = listOf(
    BrushType.CRAYON,
    BrushType.GOUACHE,
    BrushType.WATERCOLOR,
    BrushType.SAND,
  )

  // Separate unclipped foreground content from the rounded tray Surface so the selected
  // brush can bounce and peek slightly past the rim without clipping its border/halo.
  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Surface(
      modifier = Modifier.matchParentSize(),
      shape = shape,
      color = TraySurface.copy(alpha = 0.96f),
      shadowElevation = 10.dp,
      border = BorderStroke(2.dp, TrayBorder),
    ) {}

    if (isVertical) {
      Column(
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        orderedBrushes.forEach { brush ->
          BrushDockButton(
            brush = brush,
            activeColor = selectedColor,
            isSelected = brush == selectedBrush,
            isVertical = true,
            itemSize = itemSize,
            onClick = { onSelectBrush(brush) },
          )
        }
      }
    } else {
      Row(
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        orderedBrushes.forEach { brush ->
          BrushDockButton(
            brush = brush,
            activeColor = selectedColor,
            isSelected = brush == selectedBrush,
            isVertical = false,
            itemSize = itemSize,
            onClick = { onSelectBrush(brush) },
          )
        }
      }
    }
  }
}

@Composable
private fun BrushDockButton(
  brush: BrushType,
  activeColor: PaletteColor,
  isSelected: Boolean,
  isVertical: Boolean,
  itemSize: Dp,
  onClick: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()

  val scale by animateFloatAsState(
    targetValue = when {
      isPressed -> 0.88f
      isSelected -> 1.12f
      else -> 0.94f
    },
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMediumLow,
    ),
    label = "brushScale",
  )

  val popOffset by animateDpAsState(
    targetValue = if (isSelected) 5.dp else 0.dp,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMediumLow,
    ),
    label = "brushPop",
  )

  val tiltDeg by animateFloatAsState(
    targetValue = when {
      brush == BrushType.SAND && isVertical && isSelected -> -82f // Pours down-right toward the paper!
      brush == BrushType.SAND && isVertical -> -92f
      isSelected && isVertical -> 80f // Points playfully right toward the sheet!
      isVertical -> 68f
      isSelected -> -6f
      else -> 0f
    },
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessLow,
    ),
    label = "brushTilt",
  )

  val accent = Color(activeColor.argb)
  val cushionColor by animateColorAsState(
    targetValue = if (isSelected) accent.copy(alpha = 0.16f) else Color(0xFFF6EDE0).copy(alpha = 0.55f),
    label = "brushCushion",
  )
  val borderColor by animateColorAsState(
    targetValue = if (isSelected) accent.copy(alpha = 0.72f) else Color.Transparent,
    label = "brushBorder",
  )

  val label = stringResource(brushLabelRes(brush))
  val slotShape = RoundedCornerShape(22.dp)

  Box(
    modifier = Modifier
      .size(itemSize)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
        translationX = if (isVertical) popOffset.toPx() else 0f
        translationY = if (!isVertical) -popOffset.toPx() else 0f
      }
      .clip(slotShape)
      .background(cushionColor)
      .border(width = if (isSelected) 3.dp else 0.dp, color = borderColor, shape = slotShape)
      .semantics {
        contentDescription = label
        selected = isSelected
      }
      .clickable(
        interactionSource = interactionSource,
        indication = null,
        role = Role.RadioButton,
        onClick = onClick,
      ),
    contentAlignment = Alignment.Center,
  ) {
    BrushIllustration(
      brush = brush,
      activeColor = activeColor,
      modifier = Modifier
        .size(itemSize * 0.84f)
        .graphicsLayer { rotationZ = tiltDeg },
    )
  }
}

private fun brushLabelRes(brush: BrushType): Int = when (brush) {
  BrushType.GOUACHE -> R.string.brush_gouache
  BrushType.WATERCOLOR -> R.string.brush_watercolor
  BrushType.SAND -> R.string.brush_sand
  BrushType.CRAYON -> R.string.brush_crayon
}
