package com.signalbox.app.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.signalbox.app.ui.theme.SignalBoxPalette
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private val NEUMORPHIC_SHADOW_ALPHAS = floatArrayOf(0.38f, 0.24f, 0.15f, 0.09f, 0.04f)

/**
 * Generates a deterministic fine-grain noise tile once and caches it via [remember].
 */
private fun createDeterministicNoiseBitmap(tileSize: Int = 128): ImageBitmap {
    val pixels = IntArray(tileSize * tileSize)
    var state = 0x5A17C391
    for (i in pixels.indices) {
        // Lightweight xorshift32 for reproducible monochrome paper/frosted grain
        state = state xor (state shl 13)
        state = state xor (state ushr 17)
        state = state xor (state shl 5)
        val value = state and 0xFF
        val alpha = 75 + ((state ushr 8) and 0x6F)
        pixels[i] = (alpha shl 24) or (value shl 16) or (value shl 8) or value
    }
    val bitmap = Bitmap.createBitmap(tileSize, tileSize, Bitmap.Config.ARGB_8888)
    bitmap.setPixels(pixels, 0, tileSize, 0, 0, tileSize, tileSize)
    return bitmap.asImageBitmap()
}

/**
 * Diffused pastel Mesh Gradient Hero card with cached procedural grain overlay.
 */
@Composable
fun MeshGradientHeroCard(
    pendingCount: Int,
    urgentCount: Int,
    onSettingsClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(24.dp)
    val noiseBrush = remember {
        val noiseBitmap = createDeterministicNoiseBitmap(tileSize = 128)
        val noiseShader = ImageShader(noiseBitmap, TileMode.Repeated, TileMode.Repeated)
        object : ShaderBrush() {
            override fun createShader(size: Size) = noiseShader
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = 10.dp,
                shape = shape,
                ambientColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.28f),
                spotColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.22f)
            )
            .clip(shape)
            .drawBehind {
                drawRect(color = SignalBoxPalette.MeshBase)

                val maxDim = size.maxDimension.coerceAtLeast(1f)

                // Top-left soft rose pink bloom
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to SignalBoxPalette.MeshPink.copy(alpha = 0.88f),
                            0.52f to SignalBoxPalette.MeshPink.copy(alpha = 0.36f),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.14f, size.height * 0.12f),
                        radius = maxDim * 0.72f
                    )
                )

                // Top-right & center-right soft lavender glow
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to SignalBoxPalette.MeshLavender.copy(alpha = 0.86f),
                            0.54f to SignalBoxPalette.MeshLavender.copy(alpha = 0.34f),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.62f, size.height * 0.08f),
                        radius = maxDim * 0.78f
                    )
                )

                // Bottom-right serene soft blue bloom
                drawRect(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to SignalBoxPalette.MeshBlue.copy(alpha = 0.90f),
                            0.55f to SignalBoxPalette.MeshBlue.copy(alpha = 0.36f),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.90f, size.height * 0.92f),
                        radius = maxDim * 0.76f
                    )
                )

                // Gentle white veil to unify contrast for crisp dark-slate typography
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.22f),
                            Color.White.copy(alpha = 0.10f),
                            Color.White.copy(alpha = 0.28f)
                        )
                    )
                )

                // Fine procedural noise texture tiled natively on GPU
                drawRect(brush = noiseBrush, alpha = 0.055f)
            }
            .border(
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.82f)),
                shape = shape
            )
            .padding(horizontal = 22.dp, vertical = 20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    onClick = onSettingsClick,
                    shape = CircleShape,
                    color = Color.White.copy(alpha = 0.72f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.90f)),
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "⚙",
                            fontSize = 18.sp,
                            color = SignalBoxPalette.InkPrimary
                        )
                    }
                }
                Text(
                    text = "信标箱 · SignalBox",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    color = SignalBoxPalette.InkPrimary
                )
            }

            Text(
                text = "过滤群聊噪音，只留要紧 DDL",
                style = MaterialTheme.typography.bodyMedium,
                color = SignalBoxPalette.InkSecondary
            )

            Spacer(modifier = Modifier.height(4.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HeroStatusCapsule(
                    dotColor = MaterialTheme.colorScheme.primary,
                    text = "待办 $pendingCount 项"
                )
                HeroStatusCapsule(
                    dotColor = if (urgentCount > 0) {
                        MaterialTheme.colorScheme.error
                    } else {
                        SignalBoxPalette.StatusConnected
                    },
                    text = if (urgentCount > 0) "紧迫 $urgentCount 项" else "节奏平稳"
                )
            }
        }
    }
}

@Composable
private fun HeroStatusCapsule(
    dotColor: Color,
    text: String
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.White.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.90f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = SignalBoxPalette.InkPrimary,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * Subtle luminous ambient backdrop giving translucent Apple frosted glass cards real depth.
 */
@Composable
fun AppleFrostedBackdrop(
    modifier: Modifier = Modifier,
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable BoxScope.() -> Unit
) {
    val base = if (darkTheme) Color(0xFF0E131B) else SignalBoxPalette.CanvasBackground
    val c1 = if (darkTheme) Color(0xFF1B2B4F).copy(alpha = 0.65f) else SignalBoxPalette.AmbientTopStart.copy(alpha = 0.78f)
    val c2 = if (darkTheme) Color(0xFF2B204A).copy(alpha = 0.52f) else SignalBoxPalette.AmbientTopEnd.copy(alpha = 0.70f)
    val c3 = if (darkTheme) Color(0xFF123638).copy(alpha = 0.45f) else SignalBoxPalette.AmbientBottom.copy(alpha = 0.65f)

    Box(
        modifier = modifier.drawBehind {
            drawRect(color = base)
            val maxDim = size.maxDimension.coerceAtLeast(1f)
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(c1, Color.Transparent),
                    center = Offset(size.width * 0.12f, size.height * 0.06f),
                    radius = maxDim * 0.68f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(c2, Color.Transparent),
                    center = Offset(size.width * 0.92f, size.height * 0.18f),
                    radius = maxDim * 0.62f
                )
            )
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(c3, Color.Transparent),
                    center = Offset(size.width * 0.55f, size.height * 0.90f),
                    radius = maxDim * 0.68f
                )
            )
        },
        content = content
    )
}

/**
 * Translucent Apple frosted glass Bento tile with specular hairline border and soft elevation.
 */
@Composable
fun BentoCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable BoxScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val clickModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .shadow(
                elevation = 8.dp,
                shape = shape,
                ambientColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.18f),
                spotColor = SignalBoxPalette.SoftShadowTint.copy(alpha = 0.14f)
            )
            .clip(shape)
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.84f),
                        SignalBoxPalette.GlassSurface
                    )
                )
            )
            .border(
                width = 1.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.94f),
                        SignalBoxPalette.GlassBorderBottom
                    )
                ),
                shape = shape
            )
            .then(clickModifier),
        content = content
    )
}

/**
 * Tactile Neumorphic control button designed for the #EEF1F6 canvas.
 * Uses pure GPU multi-layer feathering and clipped inner bevel gradients for 100% minSdk 26 stability.
 */
@Composable
fun NeumorphicControlButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
    icon: (@Composable () -> Unit)? = null
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val pressProgress by animateFloatAsState(
        targetValue = if (isPressed) 1f else 0f,
        animationSpec = tween(durationMillis = 135),
        label = "neumorphicPressProgress"
    )
    val shape = RoundedCornerShape(cornerRadius)

    Box(
        modifier = modifier
            .graphicsLayer {
                val scale = 1f - 0.015f * pressProgress
                scaleX = scale
                scaleY = scale
            }
            .drawBehind {
                val radiusPx = cornerRadius.toPx()
                val raisedFactor = 1f - pressProgress

                // Unpressed convex outer shadows smoothly converge to zero on press
                if (raisedFactor > 0.01f) {
                    val baseOffsetPx = 4.dp.toPx() * raisedFactor
                    val steps = NEUMORPHIC_SHADOW_ALPHAS.size
                    val maxSpreadPx = 5.dp.toPx() * raisedFactor

                    for (step in (steps - 1) downTo 0) {
                        val spread = maxSpreadPx * (step.toFloat() / (steps - 1))
                        val alphaScale = NEUMORPHIC_SHADOW_ALPHAS[step] * raisedFactor
                        val expandedRadius = CornerRadius(radiusPx + spread * 0.7f)
                        val expandedSize = Size(
                            width = size.width + spread * 2f,
                            height = size.height + spread * 2f
                        )

                        // Bottom-right cool gray shadow
                        drawRoundRect(
                            color = SignalBoxPalette.NeumorphicDarkShadow.copy(alpha = alphaScale * 1.15f),
                            topLeft = Offset(baseOffsetPx - spread, baseOffsetPx - spread),
                            size = expandedSize,
                            cornerRadius = expandedRadius
                        )

                        // Top-left soft white highlight shadow
                        drawRoundRect(
                            color = SignalBoxPalette.NeumorphicLightShadow.copy(alpha = (alphaScale * 1.35f).coerceAtMost(0.95f)),
                            topLeft = Offset(-baseOffsetPx - spread, -baseOffsetPx - spread),
                            size = expandedSize,
                            cornerRadius = expandedRadius
                        )
                    }
                }

                // Surface body matching the #EEF1F6 canvas
                drawRoundRect(
                    color = SignalBoxPalette.CanvasBackground,
                    cornerRadius = CornerRadius(radiusPx)
                )

                // Subtle top-left rim highlight in raised state
                if (raisedFactor > 0.01f) {
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.78f * raisedFactor),
                                SignalBoxPalette.NeumorphicDarkShadow.copy(alpha = 0.28f * raisedFactor)
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        ),
                        cornerRadius = CornerRadius(radiusPx),
                        style = Stroke(width = 1.dp.toPx())
                    )
                }
            }
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick
            )
            .drawWithContent {
                if (pressProgress > 0.01f) {
                    drawRect(
                        color = SignalBoxPalette.NeumorphicPressedTint.copy(
                            alpha = 0.55f * pressProgress
                        )
                    )
                }

                drawContent()

                // Clipped inner concave shadow & bottom-right highlight in pressed state
                if (pressProgress > 0.01f) {
                    val depthPx = 10.dp.toPx()
                    val radiusPx = cornerRadius.toPx()

                    // Top inner cool-gray shadow
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                SignalBoxPalette.NeumorphicInnerDark.copy(alpha = 0.58f * pressProgress),
                                Color.Transparent
                            ),
                            startY = 0f,
                            endY = depthPx
                        ),
                        size = Size(size.width, depthPx)
                    )

                    // Left inner cool-gray shadow
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                SignalBoxPalette.NeumorphicInnerDark.copy(alpha = 0.50f * pressProgress),
                                Color.Transparent
                            ),
                            startX = 0f,
                            endX = depthPx
                        ),
                        size = Size(depthPx, size.height)
                    )

                    // Bottom inner soft white highlight
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(
                                Color.Transparent,
                                SignalBoxPalette.NeumorphicLightShadow.copy(alpha = 0.88f * pressProgress)
                            ),
                            startY = size.height - depthPx,
                            endY = size.height
                        ),
                        topLeft = Offset(0f, size.height - depthPx),
                        size = Size(size.width, depthPx)
                    )

                    // Right inner soft white highlight
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                Color.Transparent,
                                SignalBoxPalette.NeumorphicLightShadow.copy(alpha = 0.80f * pressProgress)
                            ),
                            startX = size.width - depthPx,
                            endX = size.width
                        ),
                        topLeft = Offset(size.width - depthPx, 0f),
                        size = Size(depthPx, size.height)
                    )

                    // Recessed inner bevel rim
                    drawRoundRect(
                        brush = Brush.linearGradient(
                            colors = listOf(
                                SignalBoxPalette.NeumorphicInnerDark.copy(alpha = 0.65f * pressProgress),
                                SignalBoxPalette.NeumorphicLightShadow.copy(alpha = 0.85f * pressProgress)
                            ),
                            start = Offset.Zero,
                            end = Offset(size.width, size.height)
                        ),
                        cornerRadius = CornerRadius(radiusPx),
                        style = Stroke(width = 1.2.dp.toPx())
                    )
                }
            }
            .padding(horizontal = 8.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (icon != null) {
                icon()
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = SignalBoxPalette.InkPrimary,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Scroll-driven reveal wrapper for LazyColumn cards.
 * Reads [LazyListState.layoutInfo] strictly inside [graphicsLayer] so scrolling triggers zero
 * recompositions or relayouts while smoothly animating cards entering from the viewport bottom.
 */
@Composable
fun ScrollDrivenRevealCard(
    itemKey: Any,
    listState: LazyListState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Box(
        modifier = modifier.graphicsLayer {
            val layoutInfo = listState.layoutInfo
            val itemInfo = layoutInfo.visibleItemsInfo.firstOrNull { it.key == itemKey }
            val progress = if (itemInfo == null) {
                1f
            } else {
                val viewportEnd = layoutInfo.viewportEndOffset
                val viewportHeight = (viewportEnd - layoutInfo.viewportStartOffset).coerceAtLeast(1)
                val distanceFromBottom = (viewportEnd - itemInfo.offset).toFloat()
                // Reveal strictly within the bottom entry zone so cards above the fold remain 100% visible
                val revealZonePx = minOf(
                    itemInfo.size.toFloat() * 0.65f,
                    viewportHeight * 0.20f
                ).coerceAtLeast(100f)
                (distanceFromBottom / revealZonePx).coerceIn(0f, 1f)
            }

            // Cubic ease-out for gentle deceleration on arrival
            val inv = 1f - progress
            val eased = 1f - inv * inv * inv

            transformOrigin = TransformOrigin.Center
            translationY = 50f * (1f - eased)
            val scale = 0.92f + 0.08f * eased
            scaleX = scale
            scaleY = scale
            alpha = eased
        }
    ) {
        content()
    }
}

/**
 * 交错淡入 (Staggered Fade In) + 物理弹簧模型（inertia / damping / bounce）：
 * 列表项按 index * 100ms 延迟从下方滑入并淡入。
 */
@Composable
fun StaggeredSpringItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay((index.coerceAtMost(8)) * 100L)
        visible = true
    }

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 260f),
        label = "staggerAlpha"
    )
    val offsetY by animateFloatAsState(
        targetValue = if (visible) 0f else 48f,
        animationSpec = spring(dampingRatio = 0.68f, stiffness = 300f),
        label = "staggerOffsetY"
    )
    val scale by animateFloatAsState(
        targetValue = if (visible) 1f else 0.95f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = 320f),
        label = "staggerScale"
    )

    Box(
        modifier = modifier.graphicsLayer {
            this.alpha = alpha
            translationY = offsetY
            scaleX = scale
            scaleY = scale
        }
    ) {
        content()
    }
}

/**
 * 丝滑状态开关 (Spring Toggle Switch)：
 * 白色圆形滑块带弹簧物理位移与按压回弹，背景从灰色平滑过渡至苹果绿 (#34C759)。
 */
@Composable
fun SignalSpringSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val isDark = isSystemInDarkTheme()
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> Color(0xFF34C759)
            isDark -> Color(0xFF3E4554)
            else -> Color(0xFFD1D5DB)
        },
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 380f),
        label = "switchTrackColor"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 460f),
        label = "switchThumbOffset"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isPressed) 30.dp else 26.dp,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "switchThumbWidth"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "switchPressScale"
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
                alpha = if (enabled) 1f else 0.5f
            }
            .size(width = 50.dp, height = 32.dp)
            .clip(CircleShape)
            .background(trackColor)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch
            ) { onCheckedChange(!checked) },
        contentAlignment = Alignment.CenterStart
    ) {
        val effectiveOffset = if (isPressed && checked) thumbOffset - 4.dp else thumbOffset
        Box(
            modifier = Modifier
                .offset(x = effectiveOffset)
                .size(width = thumbWidth, height = 26.dp)
                .shadow(elevation = 3.dp, shape = CircleShape)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/**
 * 骨架屏加载状态 (Skeleton Loader)：
 * 圆形头像占位符 + 右侧两行标题占位符 + 下方三行正文占位符，带持续脉冲闪烁效果。
 */
@Composable
fun SignalSkeletonCard(
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    val transition = rememberInfiniteTransition(label = "skeletonPulse")
    val pulseAlpha by transition.animateFloat(
        initialValue = 0.42f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeletonAlpha"
    )
    val blockColor = if (isDark) Color(0xFF2B3344) else Color(0xFFE2E8F0)
    val cardBg = if (isDark) Color(0xFF1A1F2B) else Color.White

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = cardBg,
        shadowElevation = 2.dp,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp)
                .alpha(pulseAlpha),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // 圆形头像占位符
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(blockColor)
                )
                // 右侧两行标题占位符
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(blockColor)
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.42f)
                            .height(11.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(blockColor)
                    )
                }
            }
            // 下方三行正文占位符
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.95f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(blockColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(blockColor)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.56f)
                        .height(11.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .background(blockColor)
                )
            }
        }
    }
}
