package com.signalbox.app.ui.components

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.center
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette
import kotlinx.coroutines.flow.collectLatest

internal val glassRim = Brush.linearGradient(
    0f to Color.White, 0.35f to Color(0x86FFFFFF),
    0.65f to Color(0x5CA5C3E7), 1f to Color.White
)

@Composable
internal fun Modifier.springClick(
    depth: Float = 0.06f,
    role: Role = Role.Button,
    onClick: () -> Unit
): Modifier {
    val source = remember { MutableInteractionSource() }
    return springPress(source, depth).clickable(
        interactionSource = source, indication = androidx.compose.foundation.LocalIndication.current,
        role = role, onClick = onClick
    )
}

// Use the component's interaction stream so swiping away cancels the press and
// keyboard, TalkBack and touch still share a single click handler.
@Composable
internal fun Modifier.springPress(source: MutableInteractionSource, depth: Float = 0.06f): Modifier {
    if (LocalReducedMotion.current) return this
    val compression = remember { Animatable(0f) }
    var point by remember { mutableStateOf(Offset.Unspecified) }
    LaunchedEffect(source) {
        source.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> {
                    point = event.pressPosition
                    compression.animateTo(1f, spring(0.92f, 1450f))
                }
                is PressInteraction.Release -> {
                    // A quick tap inside a scrollable can deliver both events in one frame.
                    val impulse = if (compression.value < 0.15f) 38f else 0f
                    compression.animateTo(0f, spring(0.54f, 550f), initialVelocity = impulse)
                }
                is PressInteraction.Cancel -> compression.animateTo(0f, spring(1f, 850f))
            }
        }
    }
    return graphicsLayer {
        scaleX = 1f - depth * compression.value
        scaleY = 1f - depth * 1.22f * compression.value
    }.drawWithCache {
        val highlight = Brush.radialGradient(
            listOf(Color.White, Color.Transparent),
            if (point.isSpecified) point else size.center,
            size.maxDimension.coerceAtLeast(1f) * 0.72f
        )
        onDrawWithContent {
            drawContent()
            val amount = compression.value.coerceIn(0f, 1f)
            if (amount > 0f) drawRect(highlight, alpha = amount * 0.22f)
        }
    }
}

/** The list and dock share a bottom centre. Only the dock-sized sample is filtered. */
@Composable
internal fun GlassScaffold(
    snackbar: SnackbarHostState,
    dock: @Composable RowScope.() -> Unit,
    content: @Composable BoxScope.(bottomPadding: Dp) -> Unit
) {
    val live = Build.VERSION.SDK_INT >= 31 && !LocalReducedMotion.current &&
        LocalView.current.isHardwareAccelerated
    val layer = if (live) rememberGraphicsLayer() else null
    val density = LocalDensity.current
    var dockSize by remember { mutableStateOf(IntSize.Zero) }
    val dockHeight = with(density) { if (dockSize.height > 0) dockSize.height.toDp() else 72.dp }
    val gap = 12.dp
    Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.fillMaxSize().then(if (layer == null) Modifier else Modifier.drawWithContent {
            if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                layer.record { this@drawWithContent.drawContent() }
                drawLayer(layer)
            } else {
                drawContent()
            }
        })) {
            content(dockHeight + gap * 2)
        }
        // Fade the scroll edge under the controls without blocking list gestures.
        Box(Modifier.fillMaxWidth().height(dockHeight + 40.dp).background(
            Brush.verticalGradient(listOf(Color.Transparent, Color(0x96E4F0FF), Color(0xFFE2EEFB)))
        ))
        SnackbarHost(snackbar, Modifier.padding(bottom = dockHeight + gap))
        Box(
            Modifier.padding(horizontal = 16.dp).padding(bottom = gap)
                .widthIn(max = 480.dp).fillMaxWidth()
                .onSizeChanged { dockSize = it }
                .shadow(12.dp, CircleShape, ambientColor = SignalBoxPalette.SoftShadowTint,
                    spotColor = SignalBoxPalette.InkSecondary)
                .clip(CircleShape)
        ) {
            if (layer != null && dockSize.width > 0 && Build.VERSION.SDK_INT >= 31) {
                val effect = remember(dockSize, density) {
                    with(density) { lensEffect(dockSize, 8.dp.toPx()) }
                }
                Box(Modifier.matchParentSize().graphicsLayer { renderEffect = effect }
                    .drawBehind {
                        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                            translate((size.width - layer.size.width) / 2f,
                                size.height + gap.toPx() - layer.size.height) { drawLayer(layer) }
                        }
                    })
            }
            Row(
                Modifier.fillMaxWidth()
                    .drawBehind {
                        // A hardware window may also be drawn into a software bitmap.
                        val blurred = live && drawContext.canvas.nativeCanvas.isHardwareAccelerated
                        drawRect(if (blurred) Color(0xA7ECF5FF) else Color(0xFCEAF3FF))
                    }
                    .background(Brush.verticalGradient(listOf(Color(0x9FFFFFFF), Color(0x20FFFFFF), Color(0x64FFFFFF))))
                    .border(1.5.dp, glassRim, CircleShape)
                    .padding(7.dp),
                verticalAlignment = Alignment.CenterVertically,
                content = dock
            )
        }
    }
}

@RequiresApi(31)
private fun lensEffect(size: IntSize, blur: Float): androidx.compose.ui.graphics.RenderEffect {
    val frost = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
    if (Build.VERSION.SDK_INT < 33) return frost.asComposeRenderEffect()
    return runCatching {
        // Distance from the capsule axis gives the normal around both rounded ends.
        val shader = RuntimeShader("""
            uniform shader backdrop;
            uniform float2 bounds;
            half4 main(float2 p) {
                float radius = bounds.y * 0.5;
                float2 axis = float2(clamp(p.x, radius, bounds.x - radius), radius);
                float2 normal = (p - axis) / radius;
                float edge = smoothstep(0.42, 1.0, length(normal));
                half4 c = backdrop.eval(p - normal * edge * radius * 0.38);
                return mix(c, half4(1.0), half(edge * edge * 0.28));
            }
        """)
        shader.setFloatUniform("bounds", size.width.toFloat(), size.height.toFloat())
        val lens = RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
        RenderEffect.createChainEffect(lens, frost)
    }.getOrDefault(frost).asComposeRenderEffect()
}

@Composable
internal fun SpringButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = CircleShape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit
) {
    val source = remember { MutableInteractionSource() }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.springPress(source, 0.045f).heightIn(min = 48.dp),
        interactionSource = source,
        shape = shape,
        colors = colors,
        contentPadding = contentPadding,
        content = content
    )
}
