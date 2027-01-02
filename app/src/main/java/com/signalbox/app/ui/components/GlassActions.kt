package com.signalbox.app.ui.components

import android.graphics.Canvas
import android.graphics.ComposeShader
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette
import kotlin.math.sqrt
import kotlinx.coroutines.flow.first

internal const val GlassRadius = 23f
internal fun halfSeparation(progress: Float) = 31f - 8f * progress

// A single sheet of colour, with a ribbed surface and a blue fold. The
// original gradients also supply the shader, including while the list scrolls.
internal class GlassWallpaper(width: Float, height: Float, density: Float) {
    private val pitch = 12f * density
    private val base = LinearGradient(0f, 0f, width * 0.4f, height,
        intArrayOf(0xFFFFEAD4.toInt(), 0xFFF5F8FF.toInt(), 0xFFBDDEFF.toInt(), 0xFF8DBCF4.toInt()),
        floatArrayOf(0f, 0.32f, 0.78f, 1f), Shader.TileMode.CLAMP)
    private val fold = RadialGradient(width + 44f * density, 186f * density, 345f * density,
        intArrayOf(0xFF659FF2.toInt(), 0xFF83C8FF.toInt(), 0xFFBBF2FF.toInt(),
            0xF7D7F8FF.toInt(), 0xD8579DEE.toInt(), 0x9195C4FF.toInt(), 0x00CCE7FF),
        floatArrayOf(0f, 0.31f, 0.48f, 0.495f, 0.51f, 0.66f, 1f), Shader.TileMode.CLAMP)
    private val ribs = LinearGradient(0f, 0f, pitch, pitch,
        intArrayOf(0x0B4779C1, 0x00FFFFFF, 0x10FFFFFF, 0x24FFFFFF, 0x0A4779C1),
        floatArrayOf(0f, 0.33f, 0.88f, 0.96f, 1f), Shader.TileMode.REPEAT)
    // Keep nested ComposeShader off pre-P devices.
    val pattern by lazy {
        ComposeShader(ComposeShader(base, fold, PorterDuff.Mode.SRC_OVER), ribs, PorterDuff.Mode.SRC_OVER)
    }
    private val layers = listOf(base, fold, ribs).map { Paint().apply { shader = it } }

    fun draw(canvas: Canvas) {
        for (layer in layers) canvas.drawPaint(layer)
    }
}

internal val LocalWallpaper = staticCompositionLocalOf<GlassWallpaper?> { null }

@Composable
internal fun HomeGlassBackdrop(modifier: Modifier, content: @Composable () -> Unit) {
    BoxWithConstraints(modifier) {
        val density = LocalDensity.current.density
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val wallpaper = remember(w, h, density) { GlassWallpaper(w.toFloat(), h.toFloat(), density) }
        CompositionLocalProvider(LocalWallpaper provides wallpaper) {
            Box(Modifier.fillMaxSize().drawBehind { wallpaper.draw(drawContext.canvas.nativeCanvas) }) {
                content()
            }
        }
    }
}

@Composable
internal fun GlassActions(
    notificationState: String, alert: Boolean, onNotifications: () -> Unit, onSettings: () -> Unit
) {
    val density = LocalDensity.current.density
    val wallpaper = LocalWallpaper.current ?: remember(density) {
        GlassWallpaper(120f * density, 60f * density, density)
    }
    var origin by remember { mutableStateOf(Offset.Zero) }
    var press by remember { mutableIntStateOf(0) }
    var touching by remember { mutableStateOf(false) }
    val reduced = LocalReducedMotion.current
    val bridge = remember { Animatable(0f) }
    LaunchedEffect(press, reduced) {
        if (press == 0 || reduced) {
            bridge.snapTo(0f)
            return@LaunchedEffect
        }
        // Even a tap shorter than a frame completes the first merge.
        bridge.animateTo(1f, tween(125, easing = SingleRebound))
        snapshotFlow { touching }.first { !it }
        bridge.animateTo(0f, tween(310, easing = SingleRebound))
    }
    Box(
        Modifier.size(120.dp, 60.dp)
            .onGloballyPositioned { origin = it.positionInRoot() }
            .pointerInput(reduced) {
                if (reduced) return@pointerInput
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touching = true
                    press++
                    waitForUpOrCancellation(pass = PointerEventPass.Initial)
                    touching = false
                }
            }
            .drawWithCache {
                val radius = GlassRadius * density
                val refraction = if (Build.VERSION.SDK_INT >= 33) {
                    runCatching { GlassShader(wallpaper, size.width, size.height, radius) }.getOrNull()
                } else null
                val vector = GlassOutline(wallpaper, size.width, size.height, radius)
                onDrawBehind {
                    val offset = halfSeparation(bridge.value) * density
                    val canvas = drawContext.canvas.nativeCanvas
                    if (canvas.isHardwareAccelerated && refraction != null && Build.VERSION.SDK_INT >= 33) {
                        refraction.draw(canvas, offset, origin)
                    } else {
                        vector.draw(canvas, offset, origin)
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        for (left in listOf(true, false)) {
            val source = remember { MutableInteractionSource() }
            // Keep hit areas stationary and separate even when the lenses join.
            Box(Modifier.offset(x = if (left) (-31).dp else 31.dp).size(48.dp)
                .semantics { contentDescription = if (left) notificationState else "设置" }
                .clickable(source, indication = null, role = Role.Button,
                    onClick = if (left) onNotifications else onSettings),
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.graphicsLayer {
                    translationX = (31f - halfSeparation(bridge.value)) * density * if (left) 1f else -1f
                }.springPress(source)) {
                    SignalIcon(if (left) Glyph.BELL else Glyph.SETTINGS)
                    if (left && alert) Box(Modifier.align(Alignment.TopEnd).size(9.dp)
                        .background(SignalBoxPalette.SignalOrange, CircleShape).border(1.dp, Color.White, CircleShape))
                }
            }
        }
    }
}

// Polynomial smooth union. At the midpoint the surface reaches zero while
// there is still a gap of 0.5 radii between the original two circles.
@RequiresApi(33)
private class GlassShader(
    wallpaper: GlassWallpaper, val width: Float, val height: Float, radius: Float
) {
    private val shader = RuntimeShader(GLASS_PROGRAM).apply {
        setInputShader("wallpaper", wallpaper.pattern)
        setFloatUniform("center", width / 2f, height / 2f)
        setFloatUniform("radius", radius)
    }
    private val paint = Paint().apply { shader = this@GlassShader.shader }

    fun draw(canvas: Canvas, offset: Float, origin: Offset) {
        shader.setFloatUniform("origin", origin.x, origin.y)
        shader.setFloatUniform("offsetX", offset)
        canvas.drawRect(0f, 0f, width, height, paint)
    }
}

internal const val GLASS_PROGRAM = """
uniform shader wallpaper;
uniform float2 origin;
uniform float2 center;
uniform float radius;
uniform float offsetX;

half4 main(float2 xy) {
    float2 p = (xy - center) / radius;
    float2 dx = float2(offsetX / radius, 0.0);
    float2 a = p + dx;
    float2 b = p - dx;
    float da = max(length(a), 0.0001);
    float db = max(length(b), 0.0001);
    float h = clamp(0.5 + 0.5 * (db - da), 0.0, 1.0);
    float d = mix(db, da, h) - h * (1.0 - h) - 1.0;
    float px = 1.0 / radius;
    float mask = 1.0 - smoothstep(-px, px, d);
    float shadow = 0.34 * exp(-max(0.0, d) * 10.0) * smoothstep(-1.1, 0.65, p.y);
    shadow *= 1.0 - smoothstep(0.18, 0.30, d);
    if (mask < 0.001) return half4(half3(0.035, 0.14, 0.32) * shadow, shadow);

    // One continuous field of normals, including at the neck. The curved
    // bevel folds the background back over itself close to the perimeter.
    float2 n = mix(b / db, a / da, h);
    float depth = clamp(-d, 0.0, 1.0);
    float bevel = exp(-depth * 6.5);
    float bend = (0.15 * depth + 0.77 * bevel) * (1.0 - depth * depth);
    float2 coord = xy + origin - n * radius * bend;
    float2 split = n * radius * 0.055 * bevel;
    float3 base = float3(wallpaper.eval(coord + split).r,
                         wallpaper.eval(coord).g, wallpaper.eval(coord - split).b);
    float light = dot(n, float2(-0.56, -0.83));
    float key = pow(max(0.0, light), 5.0);
    float bounce = pow(max(0.0, -light), 8.0);
    float rim = 1.0 - smoothstep(0.0, 0.025 + px, depth);
    float glint = exp(-abs(depth - 0.058) * 64.0);
    float sheen = smoothstep(0.20, 0.95, -p.y - 0.12 * n.x);
    float3 glass = mix(base, float3(0.93, 0.99, 1.0), 0.19 + 0.30 * sheen);
    glass *= 1.0 - float3(0.53, 0.39, 0.24) * bevel;
    glass += rim * (0.29 + 0.68 * key + 0.48 * bounce);
    glass += glint * (0.48 * key + 0.28 * bounce);
    glass += 0.15 * sheen + 0.31 * bevel * (key + bounce);
    float alpha = mask + (1.0 - mask) * shadow;
    return half4(half3(min(glass, float3(1.0)) * mask), half(alpha));
}
"""

// Solve the smooth union at y = 0. Distances are in units of one radius.
internal fun innerEdge(halfGap: Float) = when {
    halfGap <= 1.25f -> 0f
    halfGap < 1.5f -> sqrt(halfGap - 1.25f)
    else -> halfGap - 1f
}

// API 26–32: trace the very same zero-isoline, then clip a single magnified
// wallpaper sample. Do not draw two translucent discs over each other.
private class GlassOutline(
    wallpaper: GlassWallpaper, val width: Float, val height: Float, val radius: Float
) {
    private val outline = Path()
    private val sample = wallpaper
    private val transform = Matrix()
    private val glaze = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, height / 2 - radius, 0f, height / 2 + radius,
            intArrayOf(0xBAFFFFFF.toInt(), 0x4FFFFFFF, 0x17FFFFFF, 0x5DFFFFFF), null, Shader.TileMode.CLAMP)
    }
    private val bevel = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = radius * 0.32f
        shader = LinearGradient(0f, 0f, width, height,
            intArrayOf(0x325A84B4, 0x58084491, 0x2597E8FF, 0x65063688), null, Shader.TileMode.CLAMP)
    }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = radius * 0.047f
        shader = LinearGradient(width / 2 - radius, height / 2 - radius, width / 2 + radius, height / 2 + radius,
            intArrayOf(0xFFFFFFFF.toInt(), 0x49FFFFFF, 0xFAFFFFFF.toInt()), null, Shader.TileMode.CLAMP)
    }
    private val samples = FloatArray(97)

    fun draw(canvas: Canvas, offset: Float, origin: Offset) {
        val c = offset / radius
        val start = innerEdge(c)
        val step = (1f + c - start) / samples.lastIndex
        for (i in samples.indices) {
            val x = start + step * i
            val aa = (x - c) * (x - c)
            val bb = (x + c) * (x + c)
            var lo = 0f
            var hi = 1.25f
            repeat(12) {
                val y = (lo + hi) / 2
                val near = sqrt(aa + y * y)
                val far = sqrt(bb + y * y)
                val blend = (1f - far + near).coerceAtLeast(0f)
                if (near - blend * blend * 0.25f < 1f) lo = y else hi = y
            }
            samples[i] = radius * lo
        }
        outline.rewind()
        val cx = width / 2
        val cy = height / 2
        fun trace(side: Int, upper: Boolean, reverse: Boolean) {
            for (i in if (reverse) samples.indices.reversed() else samples.indices) {
                outline.lineTo(cx + side * radius * (start + i * step), cy + (if (upper) -samples[i] else samples[i]))
            }
        }
        outline.moveTo(cx - offset - radius, cy)
        trace(-1, true, true)
        if (start > 0) {
            trace(-1, false, false)
            outline.close()
            outline.moveTo(cx + start * radius, cy)
        }
        trace(1, true, false)
        trace(1, false, true)
        if (start == 0f) trace(-1, false, false)
        outline.close()
        canvas.save()
        canvas.clipPath(outline)
        transform.setTranslate(-origin.x, -origin.y)
        transform.postScale(1.38f, 1.38f, width / 2f, height / 2f)
        canvas.concat(transform)
        sample.draw(canvas)
        canvas.restore()
        canvas.save()
        canvas.clipPath(outline)
        canvas.drawPath(outline, bevel)
        canvas.restore()
        canvas.drawPath(outline, glaze)
        canvas.drawPath(outline, light)
    }
}
