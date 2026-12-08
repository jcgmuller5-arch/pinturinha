package com.pinturinha.app.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pinturinha.app.R
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.ui.theme.TrayBorder
import com.pinturinha.app.ui.theme.TraySurface

/**
 * Tactile 8-color paint-pot dock featuring the **7 rainbow colors**
 * (Vermelho, Laranja, Amarelo, Verde, Azul, Anil, Violeta) plus **Preto** (Black).
 *
 * Adapts automatically:
 * - Single joyful rainbow row on tablets and wide/landscape screens
 * - Two comfortable rows of 4 giant buttons (`twoRows = true`) on narrow portrait phones
 *   so 3-year-old fingertips always get generous targets!
 */
@Composable
fun ColorPaletteDock(
  selectedColor: PaletteColor,
  swatchSize: Dp,
  twoRows: Boolean,
  onSelectColor: (PaletteColor) -> Unit,
  modifier: Modifier = Modifier,
) {
  val colors = PaletteColor.entries
  // Keep swatches unclipped over the tray Surface so the selected color's bouncy pop & halo shine cleanly.
  Box(modifier = modifier, contentAlignment = Alignment.Center) {
    Surface(
      modifier = Modifier.matchParentSize(),
      shape = RoundedCornerShape(32.dp),
      color = TraySurface.copy(alpha = 0.96f),
      shadowElevation = 10.dp,
      border = BorderStroke(2.dp, TrayBorder),
    ) {}

    if (twoRows) {
      Column(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          colors.take(4).forEach { color ->
            PaintPotSwatch(
              paletteColor = color,
              isSelected = color == selectedColor,
              size = swatchSize,
              onClick = { onSelectColor(color) },
            )
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
          colors.drop(4).forEach { color ->
            PaintPotSwatch(
              paletteColor = color,
              isSelected = color == selectedColor,
              size = swatchSize,
              onClick = { onSelectColor(color) },
            )
          }
        }
      }
    } else {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        colors.forEach { color ->
          PaintPotSwatch(
            paletteColor = color,
            isSelected = color == selectedColor,
            size = swatchSize,
            onClick = { onSelectColor(color) },
          )
        }
      }
    }
  }
}

@Composable
private fun PaintPotSwatch(
  paletteColor: PaletteColor,
  isSelected: Boolean,
  size: Dp,
  onClick: () -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()

  val scale by animateFloatAsState(
    targetValue = when {
      isPressed -> 0.86f
      isSelected -> 1.15f
      else -> 0.96f
    },
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMediumLow,
    ),
    label = "swatchScale",
  )

  val liftY by animateDpAsState(
    targetValue = if (isSelected) (-4).dp else 0.dp,
    animationSpec = spring(
      dampingRatio = Spring.DampingRatioMediumBouncy,
      stiffness = Spring.StiffnessMediumLow,
    ),
    label = "swatchLift",
  )

  val base = Color(paletteColor.argb)
  val hi = Color(paletteColor.highlightArgb)
  val shadow = Color(paletteColor.shadowArgb)
  val description = stringResource(colorLabelRes(paletteColor))

  Box(
    modifier = Modifier
      .size(size)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
        translationY = liftY.toPx()
      }
      .clip(CircleShape)
      .semantics {
        contentDescription = description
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
    Canvas(modifier = Modifier.fillMaxSize()) {
      val c = Offset(this.size.width * 0.5f, this.size.height * 0.5f)
      val maxR = this.size.minDimension * 0.5f

      // Active outer glowing halo ring
      if (isSelected) {
        drawCircle(
          color = base.copy(alpha = 0.28f),
          radius = maxR,
          center = c,
        )
        drawCircle(
          color = Color.White,
          radius = maxR * 0.88f,
          center = c,
        )
      }

      // Soft recessed drop shadow under glossy paint drop
      val paintR = if (isSelected) maxR * 0.77f else maxR * 0.82f
      drawCircle(
        color = shadow.copy(alpha = 0.28f),
        radius = paintR,
        center = Offset(c.x, c.y + maxR * 0.07f),
      )

      // Rich glossy paint pot sphere
      drawCircle(
        brush = Brush.radialGradient(
          colors = listOf(hi, base, shadow),
          center = Offset(c.x - paintR * 0.28f, c.y - paintR * 0.30f),
          radius = paintR * 1.45f,
        ),
        radius = paintR,
        center = c,
      )

      // Delicate warm rim so yellow pops crisply on cream tray
      drawCircle(
        color = shadow.copy(alpha = 0.32f),
        radius = paintR,
        center = c,
        style = Stroke(width = maxR * 0.06f),
      )

      // Wet glossy specular highlight bubble (tactile inviting candy/paint sheen!)
      drawCircle(
        color = Color.White.copy(alpha = if (paletteColor == PaletteColor.BLACK) 0.38f else 0.62f),
        radius = paintR * 0.22f,
        center = Offset(c.x - paintR * 0.30f, c.y - paintR * 0.30f),
      )
      drawCircle(
        color = Color.White.copy(alpha = if (paletteColor == PaletteColor.BLACK) 0.24f else 0.44f),
        radius = paintR * 0.09f,
        center = Offset(c.x - paintR * 0.07f, c.y - paintR * 0.46f),
      )

      // Tiny cheerful white sparkle star inside active color pot
      if (isSelected) {
        val sr = paintR * 0.24f
        val sc = Offset(c.x + paintR * 0.22f, c.y + paintR * 0.20f)
        val inner = sr * 0.34f
        val star = Path().apply {
          moveTo(sc.x, sc.y - sr)
          lineTo(sc.x + inner, sc.y - inner)
          lineTo(sc.x + sr, sc.y)
          lineTo(sc.x + inner, sc.y + inner)
          lineTo(sc.x, sc.y + sr)
          lineTo(sc.x - inner, sc.y + inner)
          lineTo(sc.x - sr, sc.y)
          lineTo(sc.x - inner, sc.y - inner)
          close()
        }
        drawPath(star, color = Color.White.copy(alpha = 0.92f))
      }
    }
  }
}

private fun colorLabelRes(color: PaletteColor): Int = when (color) {
  PaletteColor.RED -> R.string.color_red
  PaletteColor.ORANGE -> R.string.color_orange
  PaletteColor.YELLOW -> R.string.color_yellow
  PaletteColor.GREEN -> R.string.color_green
  PaletteColor.BLUE -> R.string.color_blue
  PaletteColor.INDIGO -> R.string.color_indigo
  PaletteColor.VIOLET -> R.string.color_violet
  PaletteColor.BLACK -> R.string.color_black
}
