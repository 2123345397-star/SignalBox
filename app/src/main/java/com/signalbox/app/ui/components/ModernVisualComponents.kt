package com.signalbox.app.ui.components

import android.animation.ValueAnimator
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette
import kotlinx.coroutines.delay

/**
 * One observer per themed window, shared by all controls and list items.
 */
@Composable
internal fun rememberReducedMotion(): Boolean {
    val context = LocalContext.current
    val powerManager = remember(context) {
        context.applicationContext.getSystemService(PowerManager::class.java)
    }
    fun reduced() = powerManager?.isPowerSaveMode == true || !ValueAnimator.areAnimatorsEnabled()
    var reduceMotion by remember(powerManager) {
        mutableStateOf(reduced())
    }

    DisposableEffect(context, powerManager) {
        val appContext = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, intent: Intent?) {
                reduceMotion = reduced()
            }
        }
        val filter = IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                appContext.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                appContext.registerReceiver(receiver, filter)
            }
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) { reduceMotion = reduced() }
        }
        val resolver = appContext.contentResolver
        resolver.registerContentObserver(
            Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer
        )
        onDispose {
            resolver.unregisterContentObserver(observer)
            runCatching { appContext.unregisterReceiver(receiver) }
        }
    }
    return reduceMotion
}

/**
 * Subtle luminous ambient backdrop giving translucent Apple frosted glass cards real depth.
 */
@Composable
fun AppleFrostedBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val base = SignalBoxPalette.CanvasBackground
    val c1 = SignalBoxPalette.AmbientTopStart
    val c2 = SignalBoxPalette.AmbientTopEnd
    val c3 = SignalBoxPalette.AmbientBottom

    Box(
        modifier = modifier.drawWithCache {
            val maxDim = size.maxDimension.coerceAtLeast(1f)
            val topStartBrush = Brush.radialGradient(
                colors = listOf(c1, Color.Transparent),
                center = Offset(size.width * 0.04f, size.height * 0.06f),
                radius = maxDim * 0.68f
            )
            val topEndBrush = Brush.radialGradient(
                colors = listOf(c2, Color.Transparent),
                center = Offset(size.width * 0.98f, size.height * 0.18f),
                radius = size.width * 0.79f
            )
            val bottomBrush = Brush.radialGradient(
                colors = listOf(c3, Color.Transparent),
                center = Offset(size.width * 0.55f, size.height * 0.90f),
                radius = maxDim * 0.68f
            )
            onDrawBehind {
                drawRect(color = base)
                drawRect(brush = topStartBrush)
                drawRect(brush = topEndBrush)
                drawRect(brush = bottomBrush)
            }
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
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val clickModifier = if (onClick != null) {
        Modifier.springClick(onClick = onClick)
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
            .background(SignalBoxPalette.GlassSurface)
            .border(
                width = 1.dp,
                brush = glassRim,
                shape = shape
            )
            .then(clickModifier),
        content = content
    )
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
    if (LocalReducedMotion.current) {
        Box(modifier = modifier) {
            content()
        }
        return
    }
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
 * 列表项按 index * 28ms 延迟从下方滑入并淡入。
 */
@Composable
fun StaggeredSpringItem(
    index: Int,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    if (LocalReducedMotion.current) {
        Box(modifier = modifier) {
            content()
        }
        return
    }
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        delay(index.coerceIn(0, 4) * 28L)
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
            translationY = offsetY * density / 3f
            scaleX = scale
            scaleY = scale
        }
    ) {
        content()
    }
}

/**
 * 丝滑状态开关 (Spring Toggle Switch)：
 * 白色圆形滑块带弹簧物理位移与按压回弹，背景从灰色平滑过渡至信标绿。
 */
@Composable
fun SignalSpringSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val reduced = LocalReducedMotion.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val trackColor by animateColorAsState(
        targetValue = when {
            checked -> SignalBoxPalette.StatusConnected
            else -> Color(0xFFD1D5DB)
        },
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.88f, stiffness = 380f),
        label = "switchTrackColor"
    )
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 21.dp else 3.dp,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.62f, stiffness = 460f),
        label = "switchThumbOffset"
    )
    val thumbWidth by animateDpAsState(
        targetValue = if (isPressed) 30.dp else 26.dp,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.65f, stiffness = 520f),
        label = "switchThumbWidth"
    )
    val pressScale by animateFloatAsState(
        targetValue = if (isPressed) 0.95f else 1f,
        animationSpec = if (reduced) snap() else spring(dampingRatio = 0.65f, stiffness = 520f),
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
            .toggleable(
                value = checked,
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Switch
            ) { onCheckedChange(it) },
        contentAlignment = Alignment.CenterStart
    ) {
        val effectiveOffset = if (checked) thumbOffset - (thumbWidth - 26.dp) else thumbOffset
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
    val isPowerSave = LocalReducedMotion.current
    val pulseAlpha = if (isPowerSave) {
        0.72f
    } else {
        val transition = rememberInfiniteTransition(label = "skeletonPulse")
        val animated by transition.animateFloat(
            initialValue = 0.42f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 850),
                repeatMode = RepeatMode.Reverse
            ),
            label = "skeletonAlpha"
        )
        animated
    }
    val blockColor = SignalBoxPalette.CardBorder
    val cardBg = SignalBoxPalette.GlassSurface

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
                .graphicsLayer { alpha = pulseAlpha },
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
