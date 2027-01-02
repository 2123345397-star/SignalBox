package com.signalbox.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.*
import androidx.compose.ui.layout.findRootCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.theme.LocalReducedMotion
import kotlin.math.abs
import kotlin.math.sign

// Keep the pointer listener outside the moving layers so the hit area stays still.
internal class HoverMotion(val listen: Modifier, val offset: State<Offset>?)

@Composable
internal fun rememberHoverMotion(): HoverMotion {
    if (LocalReducedMotion.current) return remember { HoverMotion(Modifier, null) }
    var target by remember { mutableStateOf(Offset.Zero) }
    val offset = animateOffsetAsState(target, spring(0.76f, 430f), label = "hover")
    return remember(offset) {
        val listen = Modifier.pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    val pointer = event.changes.firstOrNull()
                    target = if (pointer?.type == PointerType.Mouse && event.type != PointerEventType.Exit &&
                        size.width > 0 && size.height > 0) {
                        Offset((2f * pointer.position.x / size.width - 1f).coerceIn(-1f, 1f),
                            (2f * pointer.position.y / size.height - 1f).coerceIn(-1f, 1f))
                    } else Offset.Zero
                }
            }
        }
        HoverMotion(listen, offset)
    }
}

internal fun Modifier.hoverLayer(motion: HoverMotion, distanceDp: Float): Modifier {
    val offset = motion.offset ?: return this
    return graphicsLayer {
        translationX = offset.value.x * distanceDp * density
        translationY = offset.value.y * distanceDp * density
    }
}

internal fun resistedPull(pull: Float, limit: Float): Float =
    if (limit <= 0f) 0f else sign(pull) * limit * (1f - 1f / (1f + abs(pull) / limit))

// Observe the handle without consuming movement. Material still owns its anchors,
// dismissal velocity, accessibility actions and nested scrolling.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun Modifier.elasticHandle(state: SheetState): Modifier {
    if (LocalReducedMotion.current) return this
    var rootHeight by remember { mutableIntStateOf(0) }
    var stretch by remember { mutableFloatStateOf(0f) }
    val displacement = animateFloatAsState(stretch, spring(0.82f, 680f), label = "sheet edge")
    return onGloballyPositioned { rootHeight = it.findRootCoordinates().size.height }
        .pointerInput(state) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                if (down.position.y > 56.dp.toPx() || rootHeight == 0) return@awaitEachGesture
                val start = state.requireOffset()
                val top = (rootHeight - size.height).coerceAtLeast(0)
                val bottom = (rootHeight - 48.dp.toPx()).coerceAtLeast(top.toFloat())
                var total = 0f
                try {
                    do {
                        val change = awaitPointerEvent(PointerEventPass.Initial).changes
                            .firstOrNull { it.id == down.id } ?: break
                        total += change.position.y - change.previousPosition.y
                        val proposed = start + total
                        val excess = proposed - proposed.coerceIn(top.toFloat(), bottom)
                        stretch = resistedPull(excess, 16.dp.toPx())
                    } while (change.pressed)
                } finally {
                    stretch = 0f
                }
            }
        }.graphicsLayer {
            val shift = displacement.value
            transformOrigin = TransformOrigin(0.5f, if (shift < 0f) 1f else 0f)
            scaleY = 1f + abs(shift) / size.height.coerceAtLeast(1f)
        }
}
