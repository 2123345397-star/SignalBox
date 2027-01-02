package com.signalbox.app.ui.screen

import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.center
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.signalbox.app.ui.SourceFilter
import com.signalbox.app.ui.components.elasticHandle
import com.signalbox.app.ui.components.rememberHoverMotion
import com.signalbox.app.ui.components.hoverLayer
import com.signalbox.app.ui.components.GlassActions
import com.signalbox.app.ui.components.Glyph
import com.signalbox.app.ui.components.SignalIcon
import com.signalbox.app.ui.components.SingleRebound
import com.signalbox.app.ui.components.SpringButton
import com.signalbox.app.ui.components.expandFromTap
import com.signalbox.app.ui.components.glassCapsule
import com.signalbox.app.ui.components.springClick
import com.signalbox.app.ui.components.trackTapOrigin
import com.signalbox.app.ui.theme.LocalReducedMotion
import com.signalbox.app.ui.theme.SignalBoxPalette as Palette
import com.signalbox.app.util.NotificationGuardStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

internal data class DashboardMetrics(
    val pendingCount: Int,
    val urgentCount: Int,
    val overdueCount: Int,
    val activeConflictCount: Int
)

@Composable
internal fun Dashboard(
    metrics: DashboardMetrics,
    guard: NotificationGuardStatus,
    onNotifications: () -> Unit,
    onSettings: () -> Unit,
    onUrgency: () -> Unit
) {
    val notificationState = when {
        !guard.listenerEnabled -> "通知监听未开启"
        !guard.isKeepAliveAndAlertReady -> "通知监听已开启，提醒设置待完善"
        else -> "通知监听已开启"
    }
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            SignalIcon(Glyph.BOX, Modifier.padding(start = 6.dp).size(26.dp))
            Text("信标箱", Modifier.padding(start = 9.dp).weight(1f),
                fontWeight = FontWeight.Bold, fontSize = 21.sp, color = Palette.InkPrimary)
            GlassActions(
                notificationState, !guard.listenerEnabled || !guard.isKeepAliveAndAlertReady,
                onNotifications, onSettings
            )
        }
        Spacer(Modifier.height(8.dp))
        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                .springClick(depth = 0.025f, onClick = onUrgency)
                .heightIn(min = 122.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            // Leave the count and its caption clear, even with enlarged system type.
            val largeType = LocalDensity.current.fontScale > 1.2f
            if (metrics.pendingCount < 1000 && (!largeType || metrics.pendingCount < 100)) {
                SignalOrb(Modifier.align(Alignment.CenterEnd)
                    .fillMaxWidth(if (largeType) 0.28f else 0.39f).height(120.dp))
            }
            Column(Modifier.padding(start = 6.dp, top = 6.dp, bottom = 6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RollingCount(metrics.pendingCount)
                    Text("项待办", Modifier.padding(start = 12.dp, top = 20.dp),
                        fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = Palette.InkPrimary)
                }
                val soon = metrics.urgentCount - metrics.overdueCount
                val status = buildList {
                    if (metrics.overdueCount > 0) add("${metrics.overdueCount} 项逾期")
                    if (soon > 0) add("$soon 项 24 小时内截止")
                    if (metrics.activeConflictCount > 0) add("${metrics.activeConflictCount} 项冲突")
                }
                Text(
                    status.joinToString(" · ").ifEmpty {
                        if (metrics.pendingCount == 0) "待办已清空" else "24 小时内没有到期任务"
                    },
                    Modifier.fillMaxWidth(0.68f),
                    style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium,
                    color = if (status.isEmpty()) Palette.InkSecondary else MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun RollingCount(target: Int) {
    if (LocalReducedMotion.current) {
        Count(target)
        return
    }
    val value by animateFloatAsState(target.toFloat(), spring(1f, 150f, 0.005f), label = "count")
    val low = value.toInt()
    val fraction = value - low
    Box(Modifier.clip(androidx.compose.ui.graphics.RectangleShape)
        .clearAndSetSemantics { contentDescription = target.toString() }) {
        Count(low, Modifier.graphicsLayer { translationY = -fraction * size.height })
        if (fraction > 0f) Count(low + 1,
            Modifier.graphicsLayer { translationY = (1f - fraction) * size.height })
    }
}

@Composable
private fun Count(value: Int, modifier: Modifier = Modifier) {
    val font = when {
        value > 999 -> 34.sp
        value > 99 -> 48.sp
        else -> 64.sp
    }
    Text("$value", modifier, fontWeight = FontWeight.Bold, fontSize = font, lineHeight = font * 1.06f,
        letterSpacing = (-2).sp, color = Palette.InkPrimary)
}

// A still, resolution-independent echo of the orange beacon in the launcher icon.
@Composable
internal fun SignalOrb(modifier: Modifier) {
    Spacer(modifier.drawWithCache {
        val r = size.minDimension * 0.215f
        val orb = size.center - Offset(0f, r * 0.45f)
        val base = size.center + Offset(0f, r * 1.18f)
        val radius = r * 1.54f
        val shell = Brush.radialGradient(
            0f to Color(0x36FFFFFF), 0.68f to Color(0x10D6F6FF),
            0.84f to Color(0x6BC8EEFF), 0.94f to Color(0x565B92D9),
            1f to Color(0xBCFFFFFF), center = orb, radius = radius
        )
        val halo = Brush.linearGradient(
            0f to Color.White, 0.36f to Color(0xB2FFFFFF), 0.55f to Color(0x394783D8), 1f to Color.White,
            start = orb - Offset(radius, radius), end = orb + Offset(radius, radius)
        )
        val sphere = Brush.radialGradient(
            0f to Color(0xFFFFEDC9), 0.24f to Color(0xFFFF994B),
            0.6f to Color(0xFFFE5013), 0.79f to Color(0xFFED4011),
            0.92f to Color(0xFFFF7817), 1f to Color(0xFFFFDB66),
            center = orb - Offset(r * 0.35f, r * 0.47f), radius = r * 1.6f
        )
        val reflected = Brush.verticalGradient(
            listOf(Color.White, Color.Transparent, Color(0xAAFFFFFF)),
            orb.y - r, orb.y + r
        )
        val glow = Brush.radialGradient(listOf(Color(0x88F56323), Color.Transparent), base, r * 1.2f)
        onDrawBehind {
            for (i in 0..3) {
                val w = r * (1.08f + i * 0.39f)
                val h = w * 0.32f
                drawOval(Color.White.copy(alpha = 0.96f - i * 0.15f), base - Offset(w, h),
                    Size(2 * w, 2 * h), style = Stroke(1.dp.toPx()))
            }
            drawCircle(glow, r * 1.2f, base)
            drawCircle(shell, radius, orb)
            drawCircle(halo, radius, orb, style = Stroke(1.2.dp.toPx()))
            drawArc(Color(0xE0FFFFFF), 208f, 59f, false,
                orb - Offset(radius, radius) * 0.92f, Size(radius, radius) * 1.84f,
                style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            drawArc(Color(0xA2FFFFFF), 22f, 35f, false,
                orb - Offset(radius, radius) * 0.86f, Size(radius, radius) * 1.72f,
                style = Stroke(3.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
            drawCircle(sphere, r, orb)
            drawCircle(reflected, r, orb, style = Stroke(1.dp.toPx()))
            drawArc(Color(0xD9FFFFFF), 214f, 42f, false,
                orb - Offset(r, r) * 0.83f, Size(r, r) * 1.66f,
                style = Stroke(2.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
    })
}

@Composable
internal fun SourceFilterStrip(
    selectedFilter: SourceFilter,
    showCompleted: Boolean,
    visibleCount: Int,
    onSelectFilter: (SourceFilter) -> Unit,
    onToggleShowCompleted: () -> Unit
) {
    Column(Modifier.padding(horizontal = 16.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("清单 · $visibleCount", Modifier.padding(start = 6.dp).weight(1f),
                color = Palette.InkPrimary, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
            Row(Modifier.clip(CircleShape).semantics { toggleableState = androidx.compose.ui.state.ToggleableState(showCompleted) }
                .springClick(role = Role.Checkbox, onClick = onToggleShowCompleted)
                .heightIn(min = 48.dp).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(16.dp).background(if (showCompleted) Palette.InkPrimary else Color.Transparent,
                    CircleShape).border(1.dp, Palette.InkSecondary, CircleShape)) {
                    if (showCompleted) SignalIcon(Glyph.CHECK, Modifier.size(16.dp), Color.White)
                }
                Text("显示已完成", Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelLarge,
                    color = Palette.InkSecondary)
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().background(Color(0x50FFFFFF), CircleShape)
            .glassCapsule().padding(horizontal = 4.dp)) {
            val filters = SourceFilter.entries
            val cell = maxOf(maxWidth / filters.size, with(LocalDensity.current) { 13.sp.toDp() * 3 + 12.dp }, 48.dp)
            val reduced = LocalReducedMotion.current
            val target = cell * selectedFilter.ordinal
            val x by animateDpAsState(target,
                if (reduced) snap() else tween(355, easing = SingleRebound), label = "sourceLens")
            Box(Modifier.horizontalScroll(rememberScrollState()).selectableGroup()) {
                Box(Modifier.matchParentSize().offset { IntOffset(x.roundToPx(), 0) }.padding(vertical = 4.dp)) {
                    Box(Modifier.width(cell).fillMaxHeight().graphicsLayer {
                        // Stretch along the path, returning to a circle-ended pill at rest.
                        val travel = (abs(target.value - x.value) / cell.value).coerceAtMost(1f)
                        scaleX = 1f + travel * 0.16f
                        scaleY = 1f - travel * 0.06f
                    }.shadow(3.dp, CircleShape)
                        .glassCapsule(blue = true))
                }
                Row {
                    filters.forEach { filter ->
                        val active = filter == selectedFilter
                        Box(
                            Modifier.width(cell).heightIn(min = 48.dp).clip(CircleShape)
                                .semantics { selected = active }
                                .springClick(role = Role.Tab) { onSelectFilter(filter) },
                            contentAlignment = Alignment.Center
                        ) {
                            Text(filter.label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                color = if (abs(x.value - cell.value * filter.ordinal) < cell.value / 2)
                                    Color.White else Palette.InkSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun RowScope.DockAction(
    label: String, icon: Glyph, primary: Boolean = false, modifier: Modifier = Modifier, onClick: () -> Unit
) {
    val hover = rememberHoverMotion()
    Column(
        modifier.weight(1f).then(hover.listen).hoverLayer(hover, 3f).clip(CircleShape)
            .then(if (primary) Modifier.glassCapsule(blue = true) else Modifier)
            .springClick(depth = 0.085f, onClick = onClick)
            .heightIn(min = 58.dp).padding(vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val ink = if (primary) Color.White else Palette.InkPrimary
        SignalIcon(icon, tint = ink)
        Text(label, color = ink, style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    }
}

private val lastSyncFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CourseSheet(
    connected: Boolean, syncing: Boolean, lastSync: Long?,
    onLogin: () -> Unit, onBrowse: () -> Unit, onSync: () -> Unit,
    onDisconnect: () -> Unit, onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState()
    ModalBottomSheet(
        sheetState = sheetState,
        modifier = Modifier.expandFromTap(sheet = true).elasticHandle(sheetState).trackTapOrigin(),
        onDismissRequest = onDismiss, containerColor = Palette.CanvasBackground
    ) {
        Column(Modifier.padding(horizontal = 22.dp).padding(bottom = 18.dp)
            .verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("学习通", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            Text(when {
                !connected -> "登录后可同步未交作业，也可以直接浏览课程。"
                syncing -> "正在同步课程与作业…"
                lastSync == null -> "已连接，尚未同步作业"
                else -> "已连接 · 上次同步 " + Instant.ofEpochMilli(lastSync)
                    .atZone(ZoneId.systemDefault()).format(lastSyncFormatter)
            }, color = Palette.InkSecondary)
            SpringButton(if (connected) onSync else onLogin, Modifier.fillMaxWidth().heightIn(min = 50.dp),
                enabled = !syncing) {
                Text(if (connected) "立即同步" else "登录学习通")
            }
            OutlinedButton(onBrowse, Modifier.fillMaxWidth().heightIn(min = 50.dp)) { Text("浏览学习通") }
            if (connected) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onLogin, enabled = !syncing) { Text("重新登录") }
                TextButton(onDisconnect, enabled = !syncing) { Text("退出登录", color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}
