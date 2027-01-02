package com.signalbox.app.ui.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.progressSemantics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.signalbox.app.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos

@Composable
internal fun StrokeLoadingRing(modifier: Modifier, strokeWidth: Dp, color: Color) {
    val phase = if (LocalReducedMotion.current) null else {
        rememberInfiniteTransition(label = "loading").animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "stroke"
        )
    }
    Canvas(modifier.progressSemantics()) {
        val t = phase?.value ?: 0.4f
        val width = strokeWidth.toPx()
        val inset = Offset(width / 2, width / 2)
        val bounds = Size(size.width - width, size.height - width)
        val style = Stroke(width, cap = StrokeCap.Round)
        val head = t * 360f - 90f
        val length = 150f - 65f * cos(t * 2 * PI).toFloat()
        drawArc(color, head - length, length, false, inset, bounds, style = style)
        for (i in 1..5) {
            drawArc(color, head - length - i * 5f, 5f, false, inset, bounds,
                alpha = (6 - i) * 0.13f, style = style)
        }
    }
}

@Composable
internal fun DetailsChevron(expanded: Boolean, modifier: Modifier, color: Color) {
    val progress by animateFloatAsState(if (expanded) 1f else 0f,
        if (LocalReducedMotion.current) snap() else spring(0.67f, 490f), label = "details path")
    Canvas(modifier) {
        val edge = size.height * (0.36f + 0.28f * progress)
        val tip = size.height - edge
        val path = Path().apply {
            moveTo(size.width * 0.21f, edge)
            lineTo(size.width * 0.5f, tip)
            lineTo(size.width * 0.79f, edge)
        }
        drawPath(path, color, style = Stroke(1.75f.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}
