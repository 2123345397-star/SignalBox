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
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import com.signalbox.app.ui.theme.LocalReducedMotion
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

// The first turning point is 6.9% beyond the target. Smoothly settle from
// there with zero final velocity, without starting another oscillation.
internal val SingleRebound = Easing { t ->
    val peak = 0.64f
    val damping = 0.85
    if (t <= peak) {
        val a = PI * t / peak
        (1 - exp(-damping * a) * (cos(a) + damping * sin(a))).toFloat()
    } else {
        val remaining = (1f - t) / (1f - peak)
        1f + exp(-damping * PI).toFloat() * remaining * remaining * (3f - 2f * remaining)
    }
}

internal const val GlassRadius = 36f
internal const val GlassTravel = 40f
internal fun halfSeparation(progress: Float) = 71f - GlassTravel * progress

// Shared coordinates for the wallpaper and both lenses. Only the small
// rectangle around the controls has to be shaded while the glass is moving.
internal class CommandWallpaper(width: Float, height: Float, density: Float) {
    private val pitch = 11f * density
    val pattern = ComposeShader(
        LinearGradient(0f, 0f, pitch, pitch,
            intArrayOf(0xFF141517.toInt(), 0xFF1F2022.toInt(), 0xFF222325.toInt(), 0xFF141517.toInt()),
            floatArrayOf(0f, 0.89f, 0.935f, 1f), Shader.TileMode.REPEAT),
        RadialGradient(width * 0.37f, height * 0.25f, maxOf(width, height) * 0.65f,
            intArrayOf(0x37FFFFFF, 0x0FFFFFFF, 0x73000000), floatArrayOf(0f, 0.48f, 1f),
            Shader.TileMode.CLAMP),
        PorterDuff.Mode.SRC_OVER
    )
    val paint = Paint().apply { shader = pattern }
}

@Composable
internal fun CommandGlass(
    wallpaper: CommandWallpaper,
    position: () -> Float,
    onToggle: () -> Unit,
    onCreate: () -> Unit,
    onDrag: (Float) -> Unit,
    onRelease: () -> Unit,
    modifier: Modifier = Modifier
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    Box(
        modifier.fillMaxWidth().height(116.dp)
            .pointerInput(Unit) {
                var sign = 1f
                detectHorizontalDragGestures(
                    onDragStart = { sign = if (it.x < size.width / 2f) 1f else -1f },
                    onDragEnd = onRelease, onDragCancel = onRelease
                ) { change, dx ->
                    change.consume()
                    onDrag(sign * dx / (GlassTravel * density))
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(264.dp, 116.dp).onGloballyPositioned { origin = it.positionInRoot() }
            .drawWithCache {
                val radius = GlassRadius * density
                val refraction = if (Build.VERSION.SDK_INT >= 33) {
                    runCatching { GlassShader(wallpaper, size.width, size.height, radius, origin) }.getOrNull()
                } else null
                val vector = GlassOutline(wallpaper, size.width, size.height, radius, origin)
                onDrawBehind {
                    val offset = halfSeparation(position()) * density
                    val canvas = drawContext.canvas.nativeCanvas
                    if (canvas.isHardwareAccelerated && refraction != null && Build.VERSION.SDK_INT >= 33) {
                        refraction.draw(canvas, offset)
                    } else {
                        vector.draw(canvas, offset)
                    }
                }
            })
        val reduced = LocalReducedMotion.current
        for (left in listOf(true, false)) {
            val source = remember { MutableInteractionSource() }
            val pressed by source.collectIsPressedAsState()
            val scale by animateFloatAsState(
                if (pressed && !reduced) 0.91f else 1f,
                animationSpec = if (pressed) tween(80) else tween(260, easing = SingleRebound),
                label = "Command press"
            )
            Box(
                Modifier.offset {
                    val x = halfSeparation(position()) * density
                    IntOffset((if (left) -x else x).roundToInt(), 0)
                }.size(54.dp).clip(CircleShape)
                    .semantics { contentDescription = if (left) "展开或收起命令" else "快速新建待办" }
                    .clickable(source, indication = null, role = Role.Button,
                        onClick = if (left) onToggle else onCreate),
                contentAlignment = Alignment.Center
            ) {
                SignalIcon(if (left) Glyph.COMMAND else Glyph.ADD,
                    Modifier.size(28.dp).graphicsLayer { scaleX = scale; scaleY = scale },
                    Color(0xFFF8F8FA))
            }
        }
    }
}

// Polynomial smooth union. At the midpoint the surface reaches zero while
// there is still a gap of 0.5 radii between the original two circles.
@RequiresApi(33)
private class GlassShader(
    wallpaper: CommandWallpaper, val width: Float, val height: Float, radius: Float, origin: Offset
) {
    private val shader = RuntimeShader(GLASS_PROGRAM).apply {
        setInputShader("wallpaper", wallpaper.pattern)
        setFloatUniform("origin", origin.x, origin.y)
        setFloatUniform("center", width / 2f, height / 2f)
        setFloatUniform("radius", radius)
    }
    private val paint = Paint().apply { shader = this@GlassShader.shader }

    fun draw(canvas: Canvas, offset: Float) {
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
    float shadow = 0.42 * exp(-max(0.0, d) * 5.8) * smoothstep(-0.95, 0.8, p.y);
    shadow *= 1.0 - smoothstep(0.38, 0.60, d);
    if (mask < 0.001) return half4(0.0, 0.0, 0.0, shadow);

    // The derivative of the union yields one normal even across the bridge.
    float2 n = mix(b / db, a / da, h);
    float depth = clamp(-d, 0.0, 1.0);
    float bevel = exp(-depth * 5.0);
    float bend = (0.13 * depth + 0.47 * bevel) * (1.0 - depth * depth);
    float2 coord = xy + origin - n * radius * bend;
    float3 base = float3(wallpaper.eval(coord).rgb);
    float3 glass = base * (1.07 - 0.46 * bevel) + float3(0.055, 0.057, 0.061);
    float light = dot(n, float2(-0.49, -0.87));
    float key = pow(max(0.0, light), 5.0);
    float bounce = pow(max(0.0, -light), 7.0);
    float rim = 1.0 - smoothstep(0.0, 0.018 + px, depth);
    float glint = exp(-abs(depth - 0.049) * 48.0);
    float sheen = pow(max(0.0, -p.y), 3.0);
    glass += rim * (0.18 + 0.60 * key + 0.38 * bounce);
    glass += glint * (0.40 * key + 0.22 * bounce);
    glass += 0.11 * sheen + 0.15 * bevel * (key + bounce);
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
    wallpaper: CommandWallpaper, val width: Float, val height: Float, val radius: Float, origin: Offset
) {
    private val outline = Path()
    private val sample = wallpaper.paint
    private val transform = Matrix().apply {
        setTranslate(-origin.x, -origin.y)
        postScale(1.23f, 1.23f, width / 2f, height / 2f)
    }
    private val glaze = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, height / 2 - radius, 0f, height / 2 + radius,
            intArrayOf(0x57FFFFFF, 0x17FFFFFF, 0x0DFFFFFF, 0x37FFFFFF), null, Shader.TileMode.CLAMP)
    }
    private val light = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = radius * 0.029f
        shader = LinearGradient(width / 2 - radius, height / 2 - radius, width / 2 + radius, height / 2 + radius,
            intArrayOf(0xD9FFFFFF.toInt(), 0x26FFFFFF, 0xA5FFFFFF.toInt()), null, Shader.TileMode.CLAMP)
    }
    private val samples = FloatArray(97)

    fun draw(canvas: Canvas, offset: Float) {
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
        canvas.concat(transform)
        canvas.drawPaint(sample)
        canvas.restore()
        canvas.drawPath(outline, glaze)
        canvas.drawPath(outline, light)
    }
}
