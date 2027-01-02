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
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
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

// Light wraps the upper left edge, then reappears along the lower
// right. The darker inner band gives the curved wall visible thickness.
internal fun Modifier.glassCapsule(blue: Boolean = false): Modifier {
    val wash = if (blue) Brush.verticalGradient(
        0f to Color(0xFF518FED), 0.14f to Color(0xFF255BB3),
        0.62f to Color(0xFF103779), 0.88f to Color(0xFF194B98), 1f to Color(0xFF63BBF6)
    ) else Brush.verticalGradient(
        0f to Color(0xADFFFFFF), 0.22f to Color(0x44FFFFFF),
        0.68f to Color(0x0AF5FCFF), 1f to Color(0x88EEFCFF)
    )
    val bevel = Brush.linearGradient(
        0f to Color(0x7FFFFFFF), 0.24f to Color(0x1B2B6BAF),
        0.70f to Color(0x102177D8), 1f to Color(0x9FFFFFFF)
    )
    return clip(CircleShape).background(wash)
        .border(3.dp, bevel, CircleShape)
        .border(1.dp, glassRim, CircleShape)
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
    val wallpaper = LocalWallpaper.current
    var dockOrigin by remember { mutableStateOf(Offset.Zero) }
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
            Brush.verticalGradient(0f to Color.Transparent, 0.4f to Color(0x48BADEFF),
                0.86f to Color(0xFFA5CAFA), 1f to Color(0xFFA1C7F9))
        ))
        SnackbarHost(snackbar, Modifier.padding(bottom = dockHeight + gap))
        Box(
            Modifier.padding(horizontal = 16.dp).padding(bottom = gap)
                .widthIn(max = 480.dp).fillMaxWidth()
                .onGloballyPositioned {
                    dockSize = it.size
                    dockOrigin = it.positionInRoot()
                }
                .shadow(12.dp, CircleShape, ambientColor = SignalBoxPalette.SoftShadowTint,
                    spotColor = SignalBoxPalette.InkSecondary)
                .clip(CircleShape)
        ) {
            if (layer != null && dockSize.width > 0 && Build.VERSION.SDK_INT >= 31) {
                val effect = remember(dockSize, density) {
                    with(density) { lensEffect(dockSize, 3.dp.toPx()) }
                }
                Box(Modifier.matchParentSize().graphicsLayer { renderEffect = effect }
                    .drawBehind {
                        if (drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                            translate(-dockOrigin.x, -dockOrigin.y) {
                                wallpaper?.draw(drawContext.canvas.nativeCanvas)
                            }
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
                        if (!blurred) {
                            // Opaque wallpaper keeps small labels legible on devices
                            // without live blur, even over a scrolled task title.
                            translate(-dockOrigin.x, -dockOrigin.y) {
                                wallpaper?.draw(drawContext.canvas.nativeCanvas)
                            }
                        }
                        drawRect(if (blurred) Color(0x73E1F1FF) else Color(0x90E2F2FF))
                    }
                    .glassCapsule()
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
                float radius = min(bounds.x, bounds.y) * 0.5;
                float2 axis = float2(clamp(p.x, radius, bounds.x - radius), radius);
                float2 normal = (p - axis) / radius;
                float depth = clamp(1.0 - length(normal), 0.0, 1.0);
                float wall = exp(-depth * 7.0);
                float2 sampleAt = p - normal * radius * (0.14 + 0.68 * wall);
                float2 prism = normal * (radius * 0.07 * wall);
                float3 c = float3(backdrop.eval(sampleAt + prism).r,
                                  backdrop.eval(sampleAt).g, backdrop.eval(sampleAt - prism).b);
                float spec = pow(abs(dot(normal, float2(0.51, 0.86))), 8.0);
                c *= 1.0 - wall * float3(0.70, 0.49, 0.25);
                c += spec * wall * 0.53;
                return half4(half3(min(c, float3(1.0))), 1.0);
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
