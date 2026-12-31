package com.signalbox.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.theme.SignalBoxPalette

internal enum class Glyph(val path: String) {
    COMMAND("M9 9 H6 A3 3 0 1 1 9 6 V18 A3 3 0 1 1 6 15 H18 A3 3 0 1 1 15 18 V6 A3 3 0 1 1 18 9 Z"),
    SEARCH("M3 10.5 a7.5 7.5 0 1 0 15 0 a7.5 7.5 0 1 0 -15 0 M16 16 L21 21"),
    LIST("M9 6 H21 M9 12 H21 M9 18 H21 M3 6 H4 M3 12 H4 M3 18 H4"),
    BOX("M6 8 H5 Q2 8 2 11 V18 Q2 21 5 21 H19 Q22 21 22 18 V11 Q22 8 19 8 H18"),
    SETTINGS("M3 7 H6 M12 7 H21 M3 17 H12 M18 17 H21 M6 7 a3 3 0 1 0 6 0 a3 3 0 1 0 -6 0 M12 17 a3 3 0 1 0 6 0 a3 3 0 1 0 -6 0"),
    BELL("M10 20 Q12 23 14 20 M5.5 10 C5.5 1 18.5 1 18.5 10 Q18.5 14 20 15 Q21 17 18 17 H6 Q3 17 4 15 Q5.5 14 5.5 10 Z M12 2 V3"),
    STUDY("M2 9 L12 4 L22 9 L12 14 Z M6 11 V17 Q12 22 18 17 V11 M22 9 V16"),
    IMPORT("M12 3 V14 M7 9 L12 14 L17 9 M3 14 V18 Q3 21 6 21 H18 Q21 21 21 18 V14"),
    FILE("M14 3 H6 Q4 3 4 5 V19 Q4 21 6 21 H18 Q20 21 20 19 V9 L14 3 V9 H20 M8 13 H16 M8 17 H13"),
    ADD("M4 12 H20 M12 4 V20"),
    DOWN("M6 9 L12 15 L18 9"),
    CHECK("M5 12 L10 17 L19 7"),
    CLOCK("M2.5 12 a9.5 9.5 0 1 0 19 0 a9.5 9.5 0 1 0 -19 0 M12 6 V12 L16 14")
}

@Composable
internal fun SignalIcon(
    icon: Glyph,
    modifier: Modifier = Modifier,
    tint: Color = SignalBoxPalette.InkPrimary
) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(23.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            val width = if (icon == Glyph.BOX) 3.2f else 1.85f
            drawPath(path, tint, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
            if (icon == Glyph.BOX) drawCircle(SignalBoxPalette.SignalOrange, 3f, Offset(12f, 5f))
        }
    }
}
