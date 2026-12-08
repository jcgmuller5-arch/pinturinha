package com.pinturinha.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import com.pinturinha.app.domain.model.BrushType
import com.pinturinha.app.domain.model.PaletteColor

/**
 * Hand-crafted playful toy-like vector illustrations for each of the 4 brushes.
 * Every tool is dynamically dipped or colored in [activeColor] so a 3-year-old
 * understands immediately — with zero words — both *what* tool and *what* color they hold.
 */
@Composable
fun BrushIllustration(
  brush: BrushType,
  activeColor: PaletteColor,
  modifier: Modifier = Modifier,
) {
  val base = Color(activeColor.argb)
  val light = Color(activeColor.highlightArgb)
  val dark = Color(activeColor.shadowArgb)

  when (brush) {
    BrushType.GOUACHE -> GouacheBrushArt(base, light, dark, modifier)
    BrushType.WATERCOLOR -> WatercolorBrushArt(base, light, dark, modifier)
    BrushType.SAND -> SandShakerArt(base, light, dark, modifier)
    BrushType.CRAYON -> WaxCrayonArt(base, light, dark, activeColor.isDark, modifier)
  }
}

/** Chunky wooden bristle paintbrush dipped generously in glossy creamy gouache paint. */
@Composable
private fun GouacheBrushArt(
  paintColor: Color,
  paintLight: Color,
  paintDark: Color,
  modifier: Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Subtle soft shadow under tool
    drawOval(
      color = Color(0x1E4A3520),
      topLeft = Offset(cx - w * 0.24f, h * 0.89f),
      size = Size(w * 0.48f, h * 0.08f),
    )

    // Chunky warm honey-wood handle
    val handlePath = Path().apply {
      moveTo(cx - w * 0.14f, h * 0.54f)
      cubicTo(cx - w * 0.20f, h * 0.72f, cx - w * 0.16f, h * 0.90f, cx, h * 0.92f)
      cubicTo(cx + w * 0.16f, h * 0.90f, cx + w * 0.20f, h * 0.72f, cx + w * 0.14f, h * 0.54f)
      close()
    }
    drawPath(
      path = handlePath,
      brush = Brush.horizontalGradient(
        colors = listOf(Color(0xFFD6944A), Color(0xFFF6C882), Color(0xFFE4A75C)),
        startX = cx - w * 0.20f,
        endX = cx + w * 0.20f,
      ),
    )
    // Friendly glossy wood highlight
    drawLine(
      color = Color.White.copy(alpha = 0.40f),
      start = Offset(cx - w * 0.05f, h * 0.61f),
      end = Offset(cx - w * 0.06f, h * 0.83f),
      strokeWidth = w * 0.042f,
      cap = StrokeCap.Round,
    )

    // Shiny silver metal ferrule
    drawRoundRect(
      brush = Brush.horizontalGradient(
        colors = listOf(Color(0xFFB5BECB), Color(0xFFF3F6FA), Color(0xFFA7B1BF)),
        startX = cx - w * 0.19f,
        endX = cx + w * 0.19f,
      ),
      topLeft = Offset(cx - w * 0.18f, h * 0.40f),
      size = Size(w * 0.36f, h * 0.16f),
      cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
    )
    drawLine(
      color = Color(0x66808B99),
      start = Offset(cx - w * 0.17f, h * 0.48f),
      end = Offset(cx + w * 0.17f, h * 0.48f),
      strokeWidth = w * 0.02f,
    )

    // Pale natural bristles base
    val bristlePath = Path().apply {
      moveTo(cx - w * 0.17f, h * 0.41f)
      lineTo(cx - w * 0.24f, h * 0.18f)
      quadraticTo(cx - w * 0.24f, h * 0.09f, cx - w * 0.10f, h * 0.09f)
      lineTo(cx + w * 0.10f, h * 0.09f)
      quadraticTo(cx + w * 0.24f, h * 0.09f, cx + w * 0.24f, h * 0.18f)
      lineTo(cx + w * 0.17f, h * 0.41f)
      close()
    }
    drawPath(bristlePath, color = Color(0xFFF1E3C6))

    // Rich thick creamy gouache paint dipped generously across upper bristles
    val dipPath = Path().apply {
      moveTo(cx - w * 0.21f, h * 0.30f)
      quadraticTo(cx - w * 0.12f, h * 0.36f, cx - w * 0.02f, h * 0.28f)
      quadraticTo(cx + w * 0.09f, h * 0.38f, cx + w * 0.17f, h * 0.29f)
      lineTo(cx + w * 0.22f, h * 0.25f)
      lineTo(cx + w * 0.24f, h * 0.18f)
      quadraticTo(cx + w * 0.24f, h * 0.07f, cx, h * 0.06f)
      quadraticTo(cx - w * 0.24f, h * 0.07f, cx - w * 0.24f, h * 0.18f)
      close()
    }
    drawPath(
      path = dipPath,
      brush = Brush.verticalGradient(
        colors = listOf(paintLight, paintColor, paintDark),
        startY = h * 0.06f,
        endY = h * 0.37f,
      ),
    )

    // Creamy bristle texture lines & plump specular sheen
    for (offset in listOf(-0.10f, 0f, 0.10f)) {
      drawLine(
        color = paintDark.copy(alpha = 0.35f),
        start = Offset(cx + w * offset, h * 0.12f),
        end = Offset(cx + w * (offset * 0.85f), h * 0.26f),
        strokeWidth = w * 0.022f,
        cap = StrokeCap.Round,
      )
    }
    drawOval(
      color = Color.White.copy(alpha = 0.55f),
      topLeft = Offset(cx - w * 0.15f, h * 0.10f),
      size = Size(w * 0.13f, h * 0.07f),
    )

    // Subtle crisp dark outline on tip so yellow stays vivid on cream trays
    drawPath(
      path = bristlePath,
      color = Color(0x283E3228),
      style = Stroke(width = w * 0.024f, join = StrokeJoin.Round),
    )
  }
}

/** Soft pointed wet watercolor brush with translucent layered wash halo & shiny droplets. */
@Composable
private fun WatercolorBrushArt(
  paintColor: Color,
  paintLight: Color,
  paintDark: Color,
  modifier: Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f

    // Translucent overlapping watercolor cloud behind brush tip (visual cue for color mixing!)
    drawCircle(
      color = paintLight.copy(alpha = 0.28f),
      radius = w * 0.27f,
      center = Offset(cx - w * 0.08f, h * 0.24f),
    )
    drawCircle(
      color = paintColor.copy(alpha = 0.22f),
      radius = w * 0.21f,
      center = Offset(cx + w * 0.13f, h * 0.19f),
    )

    // Playful floating wet droplets
    drawCircle(color = paintColor.copy(alpha = 0.72f), radius = w * 0.052f, center = Offset(cx + w * 0.27f, h * 0.26f))
    drawCircle(color = Color.White.copy(alpha = 0.7f), radius = w * 0.018f, center = Offset(cx + w * 0.255f, h * 0.245f))
    drawCircle(color = paintLight.copy(alpha = 0.82f), radius = w * 0.036f, center = Offset(cx - w * 0.27f, h * 0.17f))

    // Turquoise rounded artist handle
    val handlePath = Path().apply {
      moveTo(cx - w * 0.10f, h * 0.53f)
      cubicTo(cx - w * 0.14f, h * 0.73f, cx - w * 0.11f, h * 0.90f, cx, h * 0.92f)
      cubicTo(cx + w * 0.11f, h * 0.90f, cx + w * 0.14f, h * 0.73f, cx + w * 0.10f, h * 0.53f)
      close()
    }
    drawPath(
      path = handlePath,
      brush = Brush.horizontalGradient(
        colors = listOf(Color(0xFF3E9AB0), Color(0xFF83D9EB), Color(0xFF4FB3C9)),
        startX = cx - w * 0.14f,
        endX = cx + w * 0.14f,
      ),
    )
    drawLine(
      color = Color.White.copy(alpha = 0.45f),
      start = Offset(cx - w * 0.035f, h * 0.59f),
      end = Offset(cx - w * 0.04f, h * 0.82f),
      strokeWidth = w * 0.032f,
      cap = StrokeCap.Round,
    )

    // Warm golden brass ferrule
    drawRoundRect(
      brush = Brush.horizontalGradient(
        colors = listOf(Color(0xFFCBA042), Color(0xFFFFE49B), Color(0xFFCC9F3F)),
        startX = cx - w * 0.13f,
        endX = cx + w * 0.13f,
      ),
      topLeft = Offset(cx - w * 0.125f, h * 0.41f),
      size = Size(w * 0.25f, h * 0.14f),
      cornerRadius = CornerRadius(w * 0.045f, w * 0.045f),
    )

    // Soft plump teardrop wet watercolor hair head
    val tipPath = Path().apply {
      moveTo(cx, h * 0.05f)
      cubicTo(cx + w * 0.24f, h * 0.22f, cx + w * 0.20f, h * 0.39f, cx + w * 0.11f, h * 0.42f)
      lineTo(cx - w * 0.11f, h * 0.42f)
      cubicTo(cx - w * 0.20f, h * 0.39f, cx - w * 0.24f, h * 0.22f, cx, h * 0.05f)
      close()
    }
    drawPath(
      path = tipPath,
      brush = Brush.verticalGradient(
        colors = listOf(
          paintDark.copy(alpha = 0.90f),
          paintColor.copy(alpha = 0.82f),
          lerp(paintLight, Color.White, 0.48f),
        ),
        startY = h * 0.06f,
        endY = h * 0.42f,
      ),
    )
    // Crisp wet droplet highlight
    val sheenPath = Path().apply {
      moveTo(cx - w * 0.04f, h * 0.15f)
      quadraticTo(cx - w * 0.12f, h * 0.25f, cx - w * 0.08f, h * 0.34f)
    }
    drawPath(
      path = sheenPath,
      color = Color.White.copy(alpha = 0.68f),
      style = Stroke(width = w * 0.036f, cap = StrokeCap.Round),
    )
    drawPath(
      path = tipPath,
      color = Color(0x283E3228),
      style = Stroke(width = w * 0.022f, join = StrokeJoin.Round),
    )
  }
}

/** Playful tilted craft-sand shaker jar sprinkling sparkling colored sand grains. */
@Composable
private fun SandShakerArt(
  sandColor: Color,
  sandLight: Color,
  sandDark: Color,
  modifier: Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height

    // Little sparkling sand pile & tumbling grains pouring below-left
    val grains = listOf(
      Triple(0.24f, 0.72f, 0.034f),
      Triple(0.32f, 0.65f, 0.028f),
      Triple(0.20f, 0.80f, 0.032f),
      Triple(0.30f, 0.78f, 0.038f),
      Triple(0.38f, 0.74f, 0.026f),
      Triple(0.26f, 0.86f, 0.040f),
      Triple(0.36f, 0.85f, 0.034f),
      Triple(0.44f, 0.82f, 0.030f),
      Triple(0.16f, 0.87f, 0.028f),
      Triple(0.39f, 0.64f, 0.022f),
      Triple(0.49f, 0.87f, 0.032f),
      Triple(0.31f, 0.89f, 0.034f),
    )
    grains.forEachIndexed { idx, (gx, gy, gr) ->
      val c = when (idx % 4) {
        0 -> sandLight
        1 -> sandDark
        2 -> lerp(sandLight, Color.White, 0.58f)
        else -> sandColor
      }
      drawCircle(color = c, radius = w * gr, center = Offset(w * gx, h * gy))
    }

    // Tilted adorable clear craft-sand shaker bottle
    rotate(degrees = 36f, pivot = Offset(w * 0.56f, h * 0.44f)) {
      val left = w * 0.36f
      val top = h * 0.16f
      val jarW = w * 0.40f
      val jarH = h * 0.48f

      // Glass jar body
      drawRoundRect(
        color = Color(0xFFEFF6FA),
        topLeft = Offset(left, top),
        size = Size(jarW, jarH),
        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
      )

      // Colored sand filling inside jar
      drawRoundRect(
        brush = Brush.verticalGradient(
          colors = listOf(sandLight, sandColor, sandDark),
          startY = top + jarH * 0.20f,
          endY = top + jarH,
        ),
        topLeft = Offset(left + w * 0.03f, top + jarH * 0.24f),
        size = Size(jarW - w * 0.06f, jarH * 0.72f),
        cornerRadius = CornerRadius(w * 0.09f, w * 0.09f),
      )

      // Tiny sparkling quartz flecks inside the jar
      drawCircle(Color.White.copy(alpha = 0.72f), w * 0.022f, Offset(left + jarW * 0.28f, top + jarH * 0.48f))
      drawCircle(Color.White.copy(alpha = 0.65f), w * 0.018f, Offset(left + jarW * 0.68f, top + jarH * 0.64f))
      drawCircle(sandDark.copy(alpha = 0.55f), w * 0.024f, Offset(left + jarW * 0.52f, top + jarH * 0.78f))
      drawCircle(sandLight, w * 0.022f, Offset(left + jarW * 0.36f, top + jarH * 0.72f))

      // Glass gloss streak
      drawLine(
        color = Color.White.copy(alpha = 0.65f),
        start = Offset(left + jarW * 0.18f, top + jarH * 0.14f),
        end = Offset(left + jarW * 0.18f, top + jarH * 0.80f),
        strokeWidth = w * 0.036f,
        cap = StrokeCap.Round,
      )

      // Jar border
      drawRoundRect(
        color = Color(0x383E3228),
        topLeft = Offset(left, top),
        size = Size(jarW, jarH),
        cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
        style = Stroke(width = w * 0.026f),
      )

      // Cute warm wooden/gold shaker cap facing down-left (pouring!)
      val capY = top + jarH - h * 0.02f
      drawRoundRect(
        brush = Brush.horizontalGradient(
          colors = listOf(Color(0xFFD59B4E), Color(0xFFF6CB86), Color(0xFFD09143)),
          startX = left - w * 0.02f,
          endX = left + jarW + w * 0.02f,
        ),
        topLeft = Offset(left + w * 0.02f, capY),
        size = Size(jarW - w * 0.04f, h * 0.12f),
        cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
      )
      // Tiny shaker rim outline
      drawRoundRect(
        color = Color(0x303E3228),
        topLeft = Offset(left + w * 0.02f, capY),
        size = Size(jarW - w * 0.04f, h * 0.12f),
        cornerRadius = CornerRadius(w * 0.05f, w * 0.05f),
        style = Stroke(width = w * 0.022f),
      )
    }

    // Two cheerful little 4-point sparkle stars
    drawSparkleStar(Offset(w * 0.18f, h * 0.56f), w * 0.06f, lerp(sandLight, Color(0xFFFFF3B0), 0.5f))
    drawSparkleStar(Offset(w * 0.58f, h * 0.78f), w * 0.048f, lerp(sandLight, Color(0xFFFFF3B0), 0.5f))
  }
}

/** Iconic chunky paper-wrapped wax crayon recognizable instantly by any 3-year-old. */
@Composable
private fun WaxCrayonArt(
  waxColor: Color,
  waxLight: Color,
  waxDark: Color,
  isDarkColor: Boolean,
  modifier: Modifier,
) {
  Canvas(modifier = modifier) {
    val w = size.width
    val h = size.height
    val cx = w * 0.5f
    val bodyHalfW = w * 0.21f
    val stripeColor = if (isDarkColor) Color(0xFFF4EFE6) else Color(0xFF28232E)
    val wrapperBase = lerp(waxColor, Color.White, if (isDarkColor) 0.22f else 0.34f)
    val wrapperLight = lerp(waxLight, Color.White, if (isDarkColor) 0.32f else 0.50f)

    // Soft contact shadow
    drawOval(
      color = Color(0x1E4A3520),
      topLeft = Offset(cx - w * 0.24f, h * 0.89f),
      size = Size(w * 0.48f, h * 0.08f),
    )

    // Conical rounded wax tip
    val tipPath = Path().apply {
      moveTo(cx - bodyHalfW * 0.88f, h * 0.34f)
      lineTo(cx - w * 0.075f, h * 0.09f)
      quadraticTo(cx, h * 0.055f, cx + w * 0.075f, h * 0.09f)
      lineTo(cx + bodyHalfW * 0.88f, h * 0.34f)
      close()
    }
    drawPath(
      path = tipPath,
      brush = Brush.horizontalGradient(
        colors = listOf(waxDark, waxLight, waxColor),
        startX = cx - bodyHalfW,
        endX = cx + bodyHalfW,
      ),
    )

    // Exposed wax shoulders & bottom tail
    drawRoundRect(
      brush = Brush.horizontalGradient(
        colors = listOf(waxDark, waxLight, waxColor),
        startX = cx - bodyHalfW,
        endX = cx + bodyHalfW,
      ),
      topLeft = Offset(cx - bodyHalfW, h * 0.32f),
      size = Size(bodyHalfW * 2f, h * 0.60f),
      cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
    )

    // Classic paper wrapper sleeve
    val wrapTop = h * 0.38f
    val wrapH = h * 0.46f
    drawRect(
      brush = Brush.horizontalGradient(
        colors = listOf(wrapperBase, wrapperLight, wrapperBase),
        startX = cx - bodyHalfW,
        endX = cx + bodyHalfW,
      ),
      topLeft = Offset(cx - bodyHalfW, wrapTop),
      size = Size(bodyHalfW * 2f, wrapH),
    )

    // Top & bottom classic wavy crayon stripes
    drawWavyBand(cx - bodyHalfW, cx + bodyHalfW, wrapTop + wrapH * 0.14f, h * 0.045f, stripeColor)
    drawWavyBand(cx - bodyHalfW, cx + bodyHalfW, wrapTop + wrapH * 0.82f, h * 0.045f, stripeColor)

    // Classic center oval emblem
    drawOval(
      color = stripeColor.copy(alpha = 0.88f),
      topLeft = Offset(cx - bodyHalfW * 0.56f, wrapTop + wrapH * 0.32f),
      size = Size(bodyHalfW * 1.12f, wrapH * 0.34f),
    )
    drawOval(
      color = waxLight.copy(alpha = 0.72f),
      topLeft = Offset(cx - bodyHalfW * 0.32f, wrapTop + wrapH * 0.40f),
      size = Size(bodyHalfW * 0.64f, wrapH * 0.18f),
    )

    // Glossy left highlight strip across the rounded barrel
    drawLine(
      color = Color.White.copy(alpha = 0.42f),
      start = Offset(cx - bodyHalfW * 0.45f, h * 0.16f),
      end = Offset(cx - bodyHalfW * 0.45f, h * 0.86f),
      strokeWidth = w * 0.036f,
      cap = StrokeCap.Round,
    )

    // Gentle crisp outline for bright contrast (especially yellow!)
    drawPath(
      path = tipPath,
      color = Color(0x2A3E3228),
      style = Stroke(width = w * 0.022f, join = StrokeJoin.Round),
    )
    drawRoundRect(
      color = Color(0x2A3E3228),
      topLeft = Offset(cx - bodyHalfW, h * 0.32f),
      size = Size(bodyHalfW * 2f, h * 0.60f),
      cornerRadius = CornerRadius(w * 0.07f, w * 0.07f),
      style = Stroke(width = w * 0.024f),
    )
  }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawWavyBand(
  startX: Float,
  endX: Float,
  centerY: Float,
  thickness: Float,
  color: Color,
) {
  val span = endX - startX
  val wavePath = Path().apply {
    moveTo(startX, centerY)
    quadraticTo(startX + span * 0.25f, centerY - thickness * 0.75f, startX + span * 0.5f, centerY)
    quadraticTo(startX + span * 0.75f, centerY + thickness * 0.75f, endX, centerY)
  }
  drawPath(
    path = wavePath,
    color = color.copy(alpha = 0.88f),
    style = Stroke(width = thickness, cap = StrokeCap.Butt),
  )
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSparkleStar(
  center: Offset,
  radius: Float,
  color: Color,
) {
  val inner = radius * 0.32f
  val p = Path().apply {
    moveTo(center.x, center.y - radius)
    lineTo(center.x + inner, center.y - inner)
    lineTo(center.x + radius, center.y)
    lineTo(center.x + inner, center.y + inner)
    lineTo(center.x, center.y + radius)
    lineTo(center.x - inner, center.y + inner)
    lineTo(center.x - radius, center.y)
    lineTo(center.x - inner, center.y - inner)
    close()
  }
  drawPath(p, color = color)
}
