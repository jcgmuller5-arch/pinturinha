package com.pinturinha.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.pinturinha.app.domain.model.PaletteColor
import com.pinturinha.app.ui.theme.SaveLeafGreen
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class CelebrationKind {
  SAVED,
  NEW_PAPER,
}

private data class ConfettiPiece(
  val angleRad: Float,
  val speed: Float,
  val sizeDp: Float,
  val color: Color,
  val spinDeg: Float,
  val isStar: Boolean,
)

/**
 * Purely visual, joyful burst of rainbow stars & confetti when a 3-year-old
 * saves their artwork or unlocks a sparkling fresh sheet of paper. Zero reading needed!
 */
@Composable
fun CelebrationOverlay(
  kind: CelebrationKind?,
  triggerKey: Int,
  onFinished: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (kind == null || triggerKey == 0) return

  val progress = remember(triggerKey) { Animatable(0f) }
  val badgeScale = remember(triggerKey) { Animatable(0.2f) }

  val pieces = remember(triggerKey, kind) {
    val rainbow = PaletteColor.entries.take(7).map { Color(it.argb) }
    val count = if (kind == CelebrationKind.SAVED) 34 else 22
    List(count) { i ->
      val frac = i / count.toFloat()
      val jitter = ((i * 73) % 100) / 100f
      ConfettiPiece(
        angleRad = (frac * 2.0 * PI + jitter * 0.25).toFloat(),
        speed = 0.22f + jitter * 0.42f,
        sizeDp = 10f + ((i * 37) % 14),
        color = if (kind == CelebrationKind.NEW_PAPER && i % 2 == 0) Color(0xFFFFD84D) else rainbow[i % rainbow.size],
        spinDeg = (if (i % 2 == 0) 1f else -1f) * (140f + jitter * 220f),
        isStar = i % 2 == 0 || kind == CelebrationKind.NEW_PAPER,
      )
    }
  }

  LaunchedEffect(triggerKey) {
    launch {
      badgeScale.animateTo(
        targetValue = 1f,
        animationSpec = spring(
          dampingRatio = Spring.DampingRatioMediumBouncy,
          stiffness = Spring.StiffnessLow,
        ),
      )
    }
    progress.animateTo(
      targetValue = 1f,
      animationSpec = tween(durationMillis = 1250, easing = LinearEasing),
    )
    onFinished()
  }

  val t = progress.value
  val alpha = when {
    t < 0.70f -> 1f
    else -> (1f - (t - 0.70f) / 0.30f).coerceIn(0f, 1f)
  }
  val eased = FastOutSlowInEasing.transform(t)

  Box(modifier = modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    Canvas(modifier = Modifier.fillMaxSize()) {
      val cx = size.width * 0.5f
      val cy = size.height * 0.48f
      val span = size.minDimension

      for (p in pieces) {
        val dist = eased * span * p.speed
        val gravity = t * t * span * 0.16f
        val px = cx + cos(p.angleRad) * dist
        val py = cy + sin(p.angleRad) * dist + gravity
        val r = p.sizeDp.dp.toPx() * (1f - t * 0.25f)
        val col = p.color.copy(alpha = alpha)

        rotate(degrees = p.spinDeg * t, pivot = Offset(px, py)) {
          if (p.isStar) {
            val star = buildFivePointStar(Offset(px, py), r, r * 0.45f)
            drawPath(star, color = col)
          } else {
            drawCircle(color = col, radius = r * 0.62f, center = Offset(px, py))
          }
        }
      }
    }

    if (kind == CelebrationKind.SAVED) {
      Canvas(
        modifier = Modifier
          .size(116.dp)
          .graphicsLayer {
            scaleX = badgeScale.value
            scaleY = badgeScale.value
            this.alpha = alpha
          },
      ) {
        val c = Offset(size.width * 0.5f, size.height * 0.5f)
        drawCircle(color = Color.White, radius = size.minDimension * 0.48f, center = c)
        drawCircle(color = SaveLeafGreen, radius = size.minDimension * 0.41f, center = c)
        val check = Path().apply {
          moveTo(size.width * 0.33f, size.height * 0.52f)
          lineTo(size.width * 0.46f, size.height * 0.65f)
          lineTo(size.width * 0.69f, size.height * 0.38f)
        }
        drawPath(
          path = check,
          color = Color.White,
          style = Stroke(width = size.minDimension * 0.11f, cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
      }
    }
  }
}

private fun buildFivePointStar(center: Offset, outerR: Float, innerR: Float): Path {
  val path = Path()
  val step = PI / 5.0
  var angle = -PI / 2.0
  for (i in 0 until 10) {
    val r = if (i % 2 == 0) outerR else innerR
    val x = center.x + (cos(angle) * r).toFloat()
    val y = center.y + (sin(angle) * r).toFloat()
    if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
    angle += step
  }
  path.close()
  return path
}
