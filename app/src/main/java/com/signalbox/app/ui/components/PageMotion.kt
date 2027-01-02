package com.signalbox.app.ui.components

import android.os.SystemClock
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionOnScreen
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.signalbox.app.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// End the response at rest after the first 2.3% overshoot.
internal val SingleRebound = Easing { t ->
    val peak = 0.68f
    val damping = 1.2
    if (t <= peak) {
        val a = PI * t / peak
        (1 - exp(-damping * a) * (cos(a) + damping * sin(a))).toFloat()
    } else {
        val remaining = (1f - t) / (1f - peak)
        1f + exp(-damping * PI).toFloat() * remaining * remaining * (3f - 2f * remaining)
    }
}

// Capture only the location. The original target still owns the whole gesture.
// A notification, restored window or delayed update gets a neutral entrance.
internal class TapOrigin {
    private var pivot = TransformOrigin.Center
    private var lastUp = -1000L

    fun record(x: Float, y: Float, time: Long) {
        pivot = TransformOrigin(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
        lastUp = time
    }

    fun recent(now: Long) = if (now - lastUp in 0..450L) pivot else TransformOrigin.Center
}

internal val LocalTapOrigin = staticCompositionLocalOf { TapOrigin() }

@Composable
internal fun Modifier.trackTapOrigin(): Modifier {
    val origin = LocalTapOrigin.current
    return pointerInput(origin) {
        awaitPointerEventScope {
            while (true) {
                val up = awaitPointerEvent(PointerEventPass.Initial).changes
                    .firstOrNull { it.changedToUpIgnoreConsumed() } ?: continue
                if (size.width > 0 && size.height > 0) {
                    origin.record(up.position.x / size.width, up.position.y / size.height, SystemClock.uptimeMillis())
                }
            }
        }
    }
}

@Composable
private fun rememberPivot(sheet: Boolean): TransformOrigin {
    val source = LocalTapOrigin.current
    return remember(source, sheet) {
        val point = source.recent(SystemClock.uptimeMillis())
        if (sheet) TransformOrigin(point.pivotFractionX, 1f) else point
    }
}

internal fun pageScale(progress: Float, start: Float) = start + (1f - start) * progress

// Sheets retain Material's drag, insets and back handling. Transform the
// surface as a whole, without animating the layout or resizing text fields.
@Composable
internal fun Modifier.expandFromTap(sheet: Boolean = false): Modifier {
    if (LocalReducedMotion.current) return this
    val pivot = rememberPivot(sheet)
    val progress = remember { Animatable(0f) }
    LaunchedEffect(progress) { progress.animateTo(1f, tween(400, easing = SingleRebound)) }
    return graphicsLayer {
        transformOrigin = pivot
        scaleX = pageScale(progress.value, if (sheet) 0.54f else 0.35f)
        scaleY = scaleX
        alpha = (progress.value * 3.5f).coerceIn(0f, 1f)
    }
}

@Composable
internal fun ExpandingPage(
    onDismissRequest: () -> Unit,
    capsuleBounds: Rect? = null,
    content: @Composable (close: () -> Unit) -> Unit
) {
    val pivot = rememberPivot(sheet = false)
    val reduced = LocalReducedMotion.current
    var closing by remember { mutableStateOf(false) }
    val close = { closing = true }
    val dismiss by rememberUpdatedState(onDismissRequest)
    Dialog(
        onDismissRequest = close,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = false)
    ) {
        // Own the scrim and the motion so the OS window animation doesn't
        // dim or scale the entire screen before the first frame.
        val window = (LocalView.current.parent as? DialogWindowProvider)?.window
        DisposableEffect(window) {
            window?.setWindowAnimations(0)
            window?.setDimAmount(0f)
            onDispose { }
        }
        val progress = remember { Animatable(if (reduced) 1f else 0f) }
        val capsule = capsuleBounds?.takeUnless { it.isEmpty }
        val fluid = spring<Float>(dampingRatio = 1f, stiffness = 390f)
        LaunchedEffect(closing, reduced) {
            if (closing) {
                if (!reduced) progress.animateTo(0f, if (capsule != null) fluid else tween(205, easing = FastOutLinearInEasing))
                dismiss()
            } else if (reduced) {
                progress.snapTo(1f)
            } else {
                progress.animateTo(1f, if (capsule != null) fluid else tween(440, easing = SingleRebound))
            }
        }
        Box(Modifier.fillMaxSize().drawBehind {
            drawRect(Color(0xFF061932), alpha = 0.17f * progress.value.coerceIn(0f, 1f))
        }) {
            val reveal = if (capsule != null && !reduced) {
                var origin by remember { mutableStateOf(Offset.Zero) }
                val outline = remember { Path() }
                Modifier.onGloballyPositioned { origin = it.positionOnScreen() }.drawWithContent {
                    val p = progress.value.coerceIn(0f, 1f)
                    if (p >= 1f) drawContent() else {
                        val bounds = lerp(capsule.translate(-origin), Rect(Offset.Zero, size), p)
                        outline.reset()
                        outline.addRoundRect(RoundRect(bounds, CornerRadius(capsule.height * 0.5f * (1f - p))))
                        clipPath(outline) {
                            this@drawWithContent.drawContent()
                            drawRect(Color(0xFF3154D1), alpha = (1f - 2f * p).coerceAtLeast(0f))
                        }
                    }
                }
            } else Modifier.graphicsLayer {
                val p = progress.value
                transformOrigin = pivot
                scaleX = pageScale(p, 0.24f)
                scaleY = scaleX
                alpha = (p * 4f).coerceIn(0f, 1f)
                clip = p < 1f
                if (clip) shape = RoundedCornerShape((48f * (1f - p)).dp)
            }
            Box(Modifier.fillMaxSize().trackTapOrigin().then(reveal)) { content(close) }
            // Ignore a second tap on a disappearing page (e.g. Save).
            if (closing) Box(Modifier.fillMaxSize().pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent().changes.forEach { it.consume() }
                }
            })
        }
    }
}
