package com.pinturinha.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pinturinha.app.R
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.ui.theme.SaveLeafGreen
import com.pinturinha.app.ui.theme.SoftCoralAccent
import com.pinturinha.app.ui.theme.SoftPeachAccent
import com.pinturinha.app.ui.theme.SoftSkyAccent
import com.pinturinha.app.ui.theme.SoftWarmInk
import com.pinturinha.app.ui.theme.TrayBorder
import com.pinturinha.app.ui.theme.TraySurface
import com.pinturinha.app.ui.theme.WarmInk
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Calm, icon-only floating utility buttons safe for 3-year-olds:
 * - **Undo** (bouncy curved arrow)
 * - **New Paper / Clear** (**Hold for 1.1s** with animated rainbow progress ring so accidental taps never erase artwork!)
 * - **Save** (saves PNG directly to Gallery with celebratory star burst)
 * - **Sound toggle** & **Haptics toggle** (soft discreet controls for parents)
 */
@Composable
fun StudioUtilityBar(
  canUndo: Boolean,
  isCanvasEmpty: Boolean,
  isSaving: Boolean,
  isSoundEnabled: Boolean,
  isHapticsEnabled: Boolean,
  wiggleClearKey: Int,
  buttonSize: Dp,
  onUndo: () -> Unit,
  onClearHoldTick: (Float) -> Unit,
  onClearQuickTap: () -> Unit,
  onClearConfirmed: () -> Unit,
  onSave: () -> Unit,
  onToggleSound: () -> Unit,
  onToggleHaptics: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // Primary painting utilities capsule
    Surface(
      shape = RoundedCornerShape(28.dp),
      color = TraySurface.copy(alpha = 0.94f),
      shadowElevation = 6.dp,
      border = BorderStroke(1.8.dp, TrayBorder),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 6.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        RoundIconButton(
          size = buttonSize,
          enabled = canUndo,
          containerColor = if (canUndo) SoftPeachAccent.copy(alpha = 0.18f) else Color(0xFFF2ECE3),
          contentDescription = stringResource(R.string.action_undo),
          onClick = onUndo,
        ) {
          drawUndoIcon(if (canUndo) Color(0xFFD97214) else SoftWarmInk.copy(alpha = 0.35f))
        }

        HoldToClearButton(
          size = buttonSize,
          enabled = !isCanvasEmpty,
          wiggleKey = wiggleClearKey,
          contentDescription = stringResource(R.string.action_clear_hold),
          onHoldTick = onClearHoldTick,
          onQuickTap = onClearQuickTap,
          onConfirmed = onClearConfirmed,
        )

        RoundIconButton(
          size = buttonSize,
          enabled = !isCanvasEmpty && !isSaving,
          containerColor = if (!isCanvasEmpty) SaveLeafGreen.copy(alpha = 0.18f) else Color(0xFFF2ECE3),
          contentDescription = stringResource(R.string.action_save),
          onClick = onSave,
        ) {
          drawSavePictureIcon(if (!isCanvasEmpty) Color(0xFF1A9652) else SoftWarmInk.copy(alpha = 0.35f))
        }
      }
    }

    // Discreet parent sensory capsule (sound & tactile feedback toggles)
    val smallSize = (buttonSize * 0.86f).coerceAtLeast(42.dp)
    Surface(
      shape = RoundedCornerShape(26.dp),
      color = TraySurface.copy(alpha = 0.90f),
      shadowElevation = 4.dp,
      border = BorderStroke(1.5.dp, TrayBorder),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 5.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        RoundIconButton(
          size = smallSize,
          enabled = true,
          containerColor = if (isSoundEnabled) SoftSkyAccent.copy(alpha = 0.16f) else Color(0xFFF0EAE1),
          contentDescription = stringResource(
            if (isSoundEnabled) R.string.action_sound_on else R.string.action_sound_off,
          ),
          onClick = onToggleSound,
        ) {
          drawSpeakerIcon(
            color = if (isSoundEnabled) Color(0xFF1E78C8) else SoftWarmInk.copy(alpha = 0.55f),
            isOn = isSoundEnabled,
          )
        }

        RoundIconButton(
          size = smallSize,
          enabled = true,
          containerColor = if (isHapticsEnabled) Color(0xFF9B30FF).copy(alpha = 0.13f) else Color(0xFFF0EAE1),
          contentDescription = stringResource(
            if (isHapticsEnabled) R.string.action_haptics_on else R.string.action_haptics_off,
          ),
          onClick = onToggleHaptics,
        ) {
          drawHapticsIcon(
            color = if (isHapticsEnabled) Color(0xFF7B28CC) else SoftWarmInk.copy(alpha = 0.55f),
            isOn = isHapticsEnabled,
          )
        }
      }
    }
  }
}

@Composable
private fun RoundIconButton(
  size: Dp,
  enabled: Boolean,
  containerColor: Color,
  contentDescription: String,
  onClick: () -> Unit,
  drawIcon: DrawScope.() -> Unit,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val isPressed by interactionSource.collectIsPressedAsState()
  val scale by animateFloatAsState(
    targetValue = if (isPressed && enabled) 0.86f else 1f,
    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
    label = "btnScale",
  )

  Box(
    modifier = Modifier
      .size(size)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
      }
      .clip(CircleShape)
      .semantics {
        this.contentDescription = contentDescription
      }
      .clickable(
        interactionSource = interactionSource,
        indication = null,
        enabled = enabled,
        role = Role.Button,
        onClick = onClick,
      ),
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      drawCircle(color = containerColor)
      drawIcon()
    }
  }
}

/**
 * Press-and-hold (1.1s) Clear Paper button with animated rainbow fill ring.
 * A quick accidental toddler tap only triggers a friendly little wiggle!
 */
@Composable
private fun HoldToClearButton(
  size: Dp,
  enabled: Boolean,
  wiggleKey: Int,
  contentDescription: String,
  onHoldTick: (Float) -> Unit,
  onQuickTap: () -> Unit,
  onConfirmed: () -> Unit,
) {
  val holdDurationNs = 1_100_000_000L
  val scope = rememberCoroutineScope()
  var isHolding by remember { mutableStateOf(false) }
  var progress by remember { mutableFloatStateOf(0f) }
  val wiggleAngle = remember { Animatable(0f) }

  LaunchedEffect(wiggleKey) {
    if (wiggleKey == 0) return@LaunchedEffect
    wiggleAngle.snapTo(0f)
    wiggleAngle.animateTo(-14f, tween(55))
    wiggleAngle.animateTo(14f, tween(65))
    wiggleAngle.animateTo(-9f, tween(55))
    wiggleAngle.animateTo(8f, tween(55))
    wiggleAngle.animateTo(0f, spring(dampingRatio = Spring.DampingRatioMediumBouncy))
  }

  val scale by animateFloatAsState(
    targetValue = if (isHolding && enabled) 1.12f else 1f,
    animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
    label = "holdScale",
  )

  val rainbowSweep = remember {
    Brush.sweepGradient(
      colors = PaletteColor.entries.take(7).map { Color(it.argb) } + Color(PaletteColor.RED.argb),
    )
  }

  Box(
    modifier = Modifier
      .size(size)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
        rotationZ = wiggleAngle.value
      }
      .clip(CircleShape)
      .semantics {
        this.contentDescription = contentDescription
        this.role = Role.Button
      }
      .pointerInput(enabled) {
        if (!enabled) return@pointerInput
        detectTapGestures(
          onPress = {
            isHolding = true
            progress = 0f
            var completed = false
            val job = scope.launch {
              val startNs = withFrameNanos { it }
              var lastTickStep = 0
              while (isActive) {
                val nowNs = withFrameNanos { it }
                val p = ((nowNs - startNs).toFloat() / holdDurationNs).coerceIn(0f, 1f)
                progress = p
                val step = (p * 4f).toInt()
                if (step > lastTickStep && step in 1..3) {
                  lastTickStep = step
                  onHoldTick(p)
                }
                if (p >= 1f) {
                  completed = true
                  onConfirmed()
                  break
                }
              }
            }
            val released = tryAwaitRelease()
            job.cancel()
            val heldFraction = progress
            isHolding = false
            progress = 0f
            if (released && !completed && heldFraction < 0.85f) {
              onQuickTap()
            }
          },
        )
      },
    contentAlignment = Alignment.Center,
  ) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      drawCircle(
        color = if (enabled) SoftCoralAccent.copy(alpha = 0.16f) else Color(0xFFF2ECE3),
      )

      // Subtle dashed/faint outer guide ring when holding
      val strokeW = this.size.minDimension * 0.10f
      val inset = strokeW * 0.55f
      if (progress > 0.01f) {
        drawArc(
          brush = rainbowSweep,
          startAngle = -90f,
          sweepAngle = 360f * progress,
          useCenter = false,
          topLeft = Offset(inset, inset),
          size = Size(this.size.width - inset * 2f, this.size.height - inset * 2f),
          style = Stroke(width = strokeW, cap = StrokeCap.Round),
        )
      }

      drawFreshPaperIcon(if (enabled) Color(0xFFD64545) else SoftWarmInk.copy(alpha = 0.35f))
    }
  }
}

private fun DrawScope.drawUndoIcon(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = w * 0.095f
  val arcPath = Path().apply {
    moveTo(w * 0.29f, h * 0.43f)
    lineTo(w * 0.56f, h * 0.43f)
    cubicTo(w * 0.74f, h * 0.43f, w * 0.75f, h * 0.69f, w * 0.56f, h * 0.69f)
    lineTo(w * 0.39f, h * 0.69f)
  }
  drawPath(
    path = arcPath,
    color = color,
    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
  val arrow = Path().apply {
    moveTo(w * 0.41f, h * 0.29f)
    lineTo(w * 0.26f, h * 0.43f)
    lineTo(w * 0.41f, h * 0.57f)
  }
  drawPath(
    path = arrow,
    color = color,
    style = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round),
  )
}

/** Cute blank fresh sheet of drawing paper with a shiny corner sparkle. */
private fun DrawScope.drawFreshPaperIcon(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = w * 0.075f
  val page = Path().apply {
    moveTo(w * 0.31f, h * 0.25f)
    lineTo(w * 0.56f, h * 0.25f)
    lineTo(w * 0.69f, h * 0.38f)
    lineTo(w * 0.69f, h * 0.74f)
    lineTo(w * 0.31f, h * 0.74f)
    close()
  }
  drawPath(page, color = Color.White.copy(alpha = 0.85f))
  drawPath(
    path = page,
    color = color,
    style = Stroke(width = stroke, join = StrokeJoin.Round, cap = StrokeCap.Round),
  )
  // Folded corner
  val fold = Path().apply {
    moveTo(w * 0.55f, h * 0.26f)
    lineTo(w * 0.55f, h * 0.39f)
    lineTo(w * 0.68f, h * 0.39f)
  }
  drawPath(
    path = fold,
    color = color,
    style = Stroke(width = stroke * 0.78f, join = StrokeJoin.Round, cap = StrokeCap.Round),
  )
  // Tiny joyful sparkle star in center of clean sheet
  val cx = w * 0.48f
  val cy = h * 0.55f
  val r = w * 0.095f
  val inner = r * 0.35f
  val star = Path().apply {
    moveTo(cx, cy - r)
    lineTo(cx + inner, cy - inner)
    lineTo(cx + r, cy)
    lineTo(cx + inner, cy + inner)
    lineTo(cx, cy + r)
    lineTo(cx - inner, cy + inner)
    lineTo(cx - r, cy)
    lineTo(cx - inner, cy - inner)
    close()
  }
  drawPath(star, color = color)
}

/** Friendly chunky camera/photo-save icon recognizable to young children. */
private fun DrawScope.drawSavePictureIcon(color: Color) {
  val w = size.width
  val h = size.height
  val stroke = w * 0.078f

  // Camera body
  drawRoundRect(
    color = Color.White.copy(alpha = 0.82f),
    topLeft = Offset(w * 0.23f, h * 0.34f),
    size = Size(w * 0.54f, h * 0.39f),
    cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
  )
  drawRoundRect(
    color = color,
    topLeft = Offset(w * 0.23f, h * 0.34f),
    size = Size(w * 0.54f, h * 0.39f),
    cornerRadius = CornerRadius(w * 0.11f, w * 0.11f),
    style = Stroke(width = stroke),
  )
  // Top shutter hump
  drawRoundRect(
    color = color,
    topLeft = Offset(w * 0.38f, h * 0.25f),
    size = Size(w * 0.24f, h * 0.11f),
    cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
  )
  // Friendly lens circle
  drawCircle(
    color = color,
    radius = w * 0.115f,
    center = Offset(w * 0.50f, h * 0.54f),
    style = Stroke(width = stroke * 0.88f),
  )
  drawCircle(
    color = color.copy(alpha = 0.65f),
    radius = w * 0.042f,
    center = Offset(w * 0.50f, h * 0.54f),
  )
}

private fun DrawScope.drawSpeakerIcon(color: Color, isOn: Boolean) {
  val w = size.width
  val h = size.height
  val body = Path().apply {
    moveTo(w * 0.24f, h * 0.42f)
    lineTo(w * 0.37f, h * 0.42f)
    lineTo(w * 0.52f, h * 0.28f)
    lineTo(w * 0.52f, h * 0.72f)
    lineTo(w * 0.37f, h * 0.58f)
    lineTo(w * 0.24f, h * 0.58f)
    close()
  }
  drawPath(body, color = color)

  val stroke = w * 0.075f
  if (isOn) {
    drawArc(
      color = color,
      startAngle = -45f,
      sweepAngle = 90f,
      useCenter = false,
      topLeft = Offset(w * 0.46f, h * 0.36f),
      size = Size(w * 0.22f, h * 0.28f),
      style = Stroke(width = stroke, cap = StrokeCap.Round),
    )
    drawArc(
      color = color.copy(alpha = 0.72f),
      startAngle = -50f,
      sweepAngle = 100f,
      useCenter = false,
      topLeft = Offset(w * 0.51f, h * 0.26f),
      size = Size(w * 0.31f, h * 0.48f),
      style = Stroke(width = stroke * 0.85f, cap = StrokeCap.Round),
    )
  } else {
    drawLine(
      color = WarmInk.copy(alpha = 0.65f),
      start = Offset(w * 0.60f, h * 0.39f),
      end = Offset(w * 0.78f, h * 0.61f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
    drawLine(
      color = WarmInk.copy(alpha = 0.65f),
      start = Offset(w * 0.78f, h * 0.39f),
      end = Offset(w * 0.60f, h * 0.61f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}

private fun DrawScope.drawHapticsIcon(color: Color, isOn: Boolean) {
  val w = size.width
  val h = size.height
  val stroke = w * 0.072f
  drawRoundRect(
    color = color,
    topLeft = Offset(w * 0.36f, h * 0.27f),
    size = Size(w * 0.28f, h * 0.46f),
    cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
    style = Stroke(width = stroke),
  )
  if (isOn) {
    val leftWave = Path().apply {
      moveTo(w * 0.25f, h * 0.34f)
      quadraticTo(w * 0.17f, h * 0.50f, w * 0.25f, h * 0.66f)
    }
    val rightWave = Path().apply {
      moveTo(w * 0.75f, h * 0.34f)
      quadraticTo(w * 0.83f, h * 0.50f, w * 0.75f, h * 0.66f)
    }
    drawPath(leftWave, color = color, style = Stroke(width = stroke * 0.9f, cap = StrokeCap.Round))
    drawPath(rightWave, color = color, style = Stroke(width = stroke * 0.9f, cap = StrokeCap.Round))
  } else {
    drawLine(
      color = WarmInk.copy(alpha = 0.65f),
      start = Offset(w * 0.24f, h * 0.26f),
      end = Offset(w * 0.76f, h * 0.74f),
      strokeWidth = stroke,
      cap = StrokeCap.Round,
    )
  }
}
