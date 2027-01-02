package com.signalbox.app.ui.components

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.signalbox.app.R
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.data.local.StudyHistoryEntry
import com.signalbox.domain.service.StudySolutionParser
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

private val historyTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")

/**
 * 苹果磨砂玻璃风格应用内小信箱悬浮组件（仅限于 SignalBox 内置学习通 WebView）。
 * 透明度直接作用于背景/边框/图标，绝不对带 shadowElevation 的外层加 .alpha()，彻底杜绝正方形边框伪影。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun StudyMailboxFloatingWidget(
    settings: StudyAssistantSettings,
    mode: FloatingBallMode,
    maxWidthPx: Float,
    maxHeightPx: Float,
    onModeChange: (FloatingBallMode) -> Unit,
    onOpenExtractSheet: () -> Unit,
    onOpenPasteSheet: () -> Unit,
    onOpenHistorySheet: () -> Unit,
    onOpenSettings: () -> Unit,
    onFeedback: (String) -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val ballDp = settings.ballSize.sizeDp.dp
    val ballSizePx = with(density) { ballDp.toPx() }
    val marginPx = with(density) { 12.dp.toPx() }
    val bottomSafePx = with(density) { 24.dp.toPx() }

    val rightAnchorX = (maxWidthPx - ballSizePx - marginPx).coerceAtLeast(0f)
    val leftAnchorX = marginPx.coerceAtMost(rightAnchorX)

    var dockedRight by remember { mutableStateOf(true) }
    var targetX by remember(maxWidthPx, ballSizePx) {
        mutableFloatStateOf(if (dockedRight) rightAnchorX else leftAnchorX)
    }
    var targetY by remember(maxHeightPx, ballSizePx) {
        mutableFloatStateOf(
            (maxHeightPx * 0.62f).coerceIn(marginPx, (maxHeightPx - ballSizePx - bottomSafePx).coerceAtLeast(marginPx))
        )
    }
    var isDragging by remember { mutableStateOf(false) }
    var lastDragDx by remember { mutableFloatStateOf(0f) }
    var showQuickMenu by remember { mutableStateOf(false) }
    var interactionTick by remember { mutableIntStateOf(0) }
    var isIdleDimmed by remember { mutableStateOf(false) }

    LaunchedEffect(interactionTick, settings.idleDimEnabled, isDragging, showQuickMenu, mode) {
        isIdleDimmed = false
        if (settings.idleDimEnabled && !isDragging && !showQuickMenu && mode == FloatingBallMode.BALL) {
            delay(3_200L)
            isIdleDimmed = true
        }
    }

    val animatedX by animateFloatAsState(
        targetValue = targetX,
        animationSpec = if (isDragging) tween(0) else spring(dampingRatio = 0.78f, stiffness = 420f),
        label = "floatingBallX"
    )
    val animatedY by animateFloatAsState(
        targetValue = targetY,
        animationSpec = if (isDragging) tween(0) else spring(dampingRatio = 0.82f, stiffness = 420f),
        label = "floatingBallY"
    )
    val targetAlpha = when {
        showQuickMenu || isDragging -> 0.96f
        mode == FloatingBallMode.HIDDEN -> 0.68f
        isIdleDimmed -> settings.opacity.coerceAtMost(0.42f)
        else -> settings.opacity
    }
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(220),
        label = "floatingBallAlpha"
    )

    val glassBase = if (isDark) Color(0xFF1C2029) else Color(0xFFFDFEFF)
    val borderBase = if (isDark) Color.White else Color.White
    val iconBase = if (isDark) Color(0xFFE6EEFF) else Color(0xFF3154D1)
    val textColor = if (isDark) Color(0xFFF1F5F9) else Color(0xFF182032)
    val borderAlpha = (if (isDark) 0.24f else 0.90f) * animatedAlpha.coerceIn(0.45f, 1f)
    val iconAlpha = (animatedAlpha + 0.16f).coerceIn(0.55f, 1f)
    val crispElevation = if (isDragging || animatedAlpha >= 0.7f) 8.dp else 0.dp

    when (mode) {
        FloatingBallMode.HIDDEN -> {
            val handleWidthPx = with(density) { 10.dp.toPx() }
            val handleHeightPx = with(density) { 64.dp.toPx() }
            val handleX = if (dockedRight) (maxWidthPx - handleWidthPx).coerceAtLeast(0f) else 0f
            val handleY = targetY.coerceIn(marginPx, (maxHeightPx - handleHeightPx - bottomSafePx).coerceAtLeast(marginPx))
            val shape = if (dockedRight) {
                RoundedCornerShape(topStart = 12.dp, bottomStart = 12.dp)
            } else {
                RoundedCornerShape(topEnd = 12.dp, bottomEnd = 12.dp)
            }
            Surface(
                onClick = {
                    interactionTick++
                    onModeChange(FloatingBallMode.BALL)
                    onFeedback("点击小信箱识别当前页")
                },
                shape = shape,
                color = iconBase.copy(alpha = 0.80f),
                shadowElevation = 0.dp,
                modifier = Modifier
                    .offset { IntOffset(handleX.roundToInt(), handleY.roundToInt()) }
                    .size(width = 10.dp, height = 64.dp)
                    .clip(shape)
                    .pointerInput(dockedRight) {
                        detectDragGestures { change, dragAmount ->
                            change.consume()
                            val pulledIn = (dockedRight && dragAmount.x < -12f) || (!dockedRight && dragAmount.x > 12f)
                            if (pulledIn) {
                                interactionTick++
                                onModeChange(FloatingBallMode.BALL)
                            }
                        }
                    }
            ) {}
        }

        FloatingBallMode.TOOLBAR -> {
            val barWidthPx = with(density) { 290.dp.toPx() }
            val barHeightPx = with(density) { 46.dp.toPx() }
            val barX = if (dockedRight) {
                (maxWidthPx - barWidthPx - marginPx).coerceAtLeast(marginPx)
            } else {
                marginPx
            }
            val barY = animatedY.coerceIn(marginPx, (maxHeightPx - barHeightPx - bottomSafePx).coerceAtLeast(marginPx))
            val barShape = RoundedCornerShape(23.dp)

            Surface(
                shape = barShape,
                color = glassBase.copy(alpha = animatedAlpha.coerceAtLeast(0.76f)),
                border = BorderStroke(1.dp, borderBase.copy(alpha = borderAlpha)),
                shadowElevation = crispElevation,
                modifier = Modifier
                    .offset { IntOffset(barX.roundToInt(), barY.roundToInt()) }
                    .height(46.dp)
                    .clip(barShape)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Surface(
                        onClick = {
                            interactionTick++
                            onModeChange(FloatingBallMode.BALL)
                        },
                        shape = CircleShape,
                        color = iconBase.copy(alpha = if (isDark) 0.2f else 0.12f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_launcher_monochrome),
                                contentDescription = "小信箱",
                                tint = iconBase.copy(alpha = iconAlpha),
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    ToolbarActionText("识页", textColor) {
                        interactionTick++
                        onOpenExtractSheet()
                    }
                    ToolbarActionText("粘贴", textColor) {
                        interactionTick++
                        onOpenPasteSheet()
                    }
                    ToolbarActionText("历史", textColor) {
                        interactionTick++
                        onOpenHistorySheet()
                    }
                    ToolbarActionText("隐藏", textColor.copy(alpha = 0.72f)) {
                        onModeChange(FloatingBallMode.HIDDEN)
                        onFeedback("已隐藏，点边缘细条恢复")
                    }
                    ToolbarActionText("设置", textColor.copy(alpha = 0.72f)) {
                        interactionTick++
                        onOpenSettings()
                    }
                }
            }
        }

        FloatingBallMode.BALL -> {
            Box(
                modifier = Modifier
                    .offset { IntOffset(animatedX.roundToInt(), animatedY.roundToInt()) }
            ) {
                // 直接对背景色与边框施加 alpha，避免外层 alpha layer 露出方形阴影角
                Surface(
                    shape = CircleShape,
                    color = glassBase.copy(alpha = animatedAlpha),
                    border = BorderStroke(1.2.dp, borderBase.copy(alpha = borderAlpha)),
                    shadowElevation = crispElevation,
                    modifier = Modifier
                        .size(ballDp)
                        .clip(CircleShape)
                        .pointerInput(maxWidthPx, maxHeightPx, ballSizePx, settings.autoEdgeSnap) {
                            detectDragGestures(
                                onDragStart = {
                                    isDragging = true
                                    lastDragDx = 0f
                                    interactionTick++
                                },
                                onDragEnd = {
                                    isDragging = false
                                    interactionTick++
                                    val centerX = targetX + ballSizePx / 2f
                                    val nearRight = centerX >= maxWidthPx / 2f
                                    val flungOutward = (nearRight && lastDragDx > 20f) || (!nearRight && lastDragDx < -20f)
                                    if (flungOutward) {
                                        dockedRight = nearRight
                                        onModeChange(FloatingBallMode.HIDDEN)
                                        onFeedback("已隐藏，点边缘细条恢复")
                                    } else if (settings.autoEdgeSnap) {
                                        dockedRight = nearRight
                                        targetX = if (nearRight) rightAnchorX else leftAnchorX
                                        onFeedback("已自动贴边，减少遮挡")
                                    }
                                },
                                onDragCancel = { isDragging = false },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    lastDragDx = dragAmount.x
                                    val upperX = (maxWidthPx - ballSizePx).coerceAtLeast(0f)
                                    val upperY = (maxHeightPx - ballSizePx - bottomSafePx).coerceAtLeast(marginPx)
                                    targetX = (targetX + dragAmount.x).coerceIn(0f, upperX)
                                    targetY = (targetY + dragAmount.y).coerceIn(marginPx, upperY)
                                }
                            )
                        }
                        .combinedClickable(
                            onClick = {
                                interactionTick++
                                onOpenExtractSheet()
                            },
                            onDoubleClick = {
                                interactionTick++
                                onModeChange(FloatingBallMode.TOOLBAR)
                                onFeedback("已切换工具栏模式")
                            },
                            onLongClick = {
                                interactionTick++
                                showQuickMenu = true
                            }
                        )
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            painter = painterResource(R.drawable.ic_launcher_monochrome),
                            contentDescription = "小信箱解析助手",
                            tint = iconBase.copy(alpha = iconAlpha),
                            modifier = Modifier.size(ballDp * 0.80f)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showQuickMenu,
                    onDismissRequest = { showQuickMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("识别当前页面") },
                        onClick = {
                            showQuickMenu = false
                            onOpenExtractSheet()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("粘贴题目并解析") },
                        onClick = {
                            showQuickMenu = false
                            onOpenPasteSheet()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("历史记录") },
                        onClick = {
                            showQuickMenu = false
                            onOpenHistorySheet()
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("切换工具栏模式") },
                        onClick = {
                            showQuickMenu = false
                            onModeChange(FloatingBallMode.TOOLBAR)
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("隐藏到边缘") },
                        onClick = {
                            showQuickMenu = false
                            onModeChange(FloatingBallMode.HIDDEN)
                            onFeedback("已隐藏，点边缘细条恢复")
                        }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("设置") },
                        onClick = {
                            showQuickMenu = false
                            onOpenSettings()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun ToolbarActionText(
    label: String,
    color: Color,
    onClick: () -> Unit
) {
    TextButton(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.height(36.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = color
        )
    }
}

@Composable
fun StudyAnswerStripBar(
    answers: List<Pair<String, String>>,
    fallbackText: String?,
    isExplaining: Boolean,
    progressLabel: String?,
    errorMessage: String?,
    maxWidthPx: Float,
    maxHeightPx: Float,
    page: Int,
    onPageChange: (Int) -> Unit,
    onOpenDetail: () -> Unit,
    onRetry: () -> Unit,
    onCollapse: () -> Unit,
    pageSize: Int = 8
) {
    val isDark = isSystemInDarkTheme()
    val density = LocalDensity.current
    val marginPx = with(density) { 10.dp.toPx() }
    val barHeightPx = with(density) { 54.dp.toPx() }
    val bottomSafePx = with(density) { 20.dp.toPx() }
    var barY by remember(maxHeightPx) {
        mutableFloatStateOf(
            (maxHeightPx * 0.10f).coerceIn(marginPx, (maxHeightPx - barHeightPx - bottomSafePx).coerceAtLeast(marginPx))
        )
    }

    val totalPages = if (answers.isEmpty()) 1 else ((answers.size - 1) / pageSize) + 1
    val safePage = page.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
    val pageItems = if (answers.isNotEmpty()) {
        val from = safePage * pageSize
        val to = (from + pageSize).coerceAtMost(answers.size)
        answers.subList(from, to)
    } else {
        emptyList()
    }

    val glassBg = (if (isDark) Color(0xFF1A202C) else Color(0xFFFCFDFF)).copy(alpha = 0.94f)
    val borderCol = (if (isDark) Color.White else Color(0xFF3154D1)).copy(alpha = if (isDark) 0.22f else 0.20f)
    val accent = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    val numColor = if (isDark) Color(0xFFCBD5E1) else Color(0xFF475569)
    val chipBg = if (isDark) Color(0xFF273244) else Color(0xFFEAF1FF)

    Surface(
        shape = RoundedCornerShape(18.dp),
        color = glassBg,
        border = BorderStroke(1.dp, borderCol),
        shadowElevation = 10.dp,
        modifier = Modifier
            .offset { IntOffset(marginPx.roundToInt(), barY.roundToInt()) }
            .width(with(density) { (maxWidthPx - marginPx * 2f).coerceAtLeast(220f).toDp() })
            .height(54.dp)
            .pointerInput(maxHeightPx) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    barY = (barY + dragAmount.y).coerceIn(
                        marginPx,
                        (maxHeightPx - barHeightPx - bottomSafePx).coerceAtLeast(marginPx)
                    )
                }
            }
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Left mailbox button -> opens full sheet (history / detailed explanation / copy)
            Surface(
                onClick = onOpenDetail,
                shape = CircleShape,
                color = chipBg,
                modifier = Modifier.size(34.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_launcher_monochrome),
                        contentDescription = "查看解析与历史",
                        tint = accent,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            // Middle: compact question number + answer chips (ONLY number & answer)
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                when {
                    pageItems.isNotEmpty() -> {
                        pageItems.forEach { (num, ans) ->
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = chipBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = num,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = numColor,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                    Text(
                                        text = ans,
                                        style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                                        color = accent,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        if (isExplaining) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(14.dp),
                                strokeWidth = 2.dp,
                                color = accent
                            )
                        }
                    }

                    isExplaining -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = accent
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = progressLabel ?: "极速识题中…",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    !errorMessage.isNullOrBlank() -> {
                        Text(
                            text = errorMessage,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        TextButton(onClick = onRetry) {
                            Text("重试", style = MaterialTheme.typography.labelSmall)
                        }
                    }

                    !fallbackText.isNullOrBlank() -> {
                        Text(
                            text = fallbackText.lines().firstOrNull().orEmpty(),
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    else -> {
                        Text(
                            text = "点小信箱图标看详情",
                            style = MaterialTheme.typography.labelSmall,
                            color = numColor,
                            maxLines = 1
                        )
                    }
                }
            }

            // Right: pagination button (prev / next page) + collapse to ball
            if (totalPages > 1) {
                if (safePage > 0) {
                    Surface(
                        onClick = { onPageChange(safePage - 1) },
                        shape = RoundedCornerShape(8.dp),
                        color = chipBg
                    ) {
                        Text(
                            text = "‹",
                            style = MaterialTheme.typography.labelLarge,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 4.dp)
                        )
                    }
                }
                Surface(
                    onClick = { onPageChange(if (safePage < totalPages - 1) safePage + 1 else 0) },
                    shape = RoundedCornerShape(8.dp),
                    color = accent
                ) {
                    Text(
                        text = if (safePage < totalPages - 1) "下页 ${safePage + 1}/$totalPages" else "回首页",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 5.dp)
                    )
                }
            }

            Surface(
                onClick = onCollapse,
                shape = CircleShape,
                color = (if (isDark) Color.White else Color.Black).copy(alpha = 0.07f),
                modifier = Modifier.size(28.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.labelLarge,
                        color = numColor,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

@Composable
fun FloatingHintBanner(
    message: String?,
    modifier: Modifier = Modifier
) {
    val isDark = isSystemInDarkTheme()
    AnimatedVisibility(
        visible = !message.isNullOrBlank(),
        enter = fadeIn(tween(180)),
        exit = fadeOut(tween(260)),
        modifier = modifier
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = (if (isDark) Color(0xFF1E293B) else Color(0xFF182032)).copy(alpha = 0.88f),
            shadowElevation = 6.dp
        ) {
            Text(
                text = message.orEmpty(),
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StudyExplainSheet(
    questionText: String,
    isExplaining: Boolean,
    explainingProgress: String? = null,
    detectedQuestionCount: Int = 0,
    fastAnswerMode: Boolean = true,
    onFastAnswerModeChange: (Boolean) -> Unit = {},
    explanationText: String?,
    explanationMeta: String?,
    errorMessage: String?,
    historyEntries: List<StudyHistoryEntry> = emptyList(),
    initialTabHistory: Boolean = false,
    onQuestionTextChange: (String) -> Unit,
    onReExtract: () -> Unit,
    onPasteFromClipboard: (String) -> Unit,
    onExplain: () -> Unit,
    onOpenHistoryEntry: (StudyHistoryEntry) -> Unit = {},
    onDeleteHistoryEntry: (String) -> Unit = {},
    onClearHistory: () -> Unit = {},
    onFeedback: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val isDark = isSystemInDarkTheme()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val sheetBg = if (isDark) Color(0xFF141821) else Color(0xFFF7F9FC)
    val cardBg = if (isDark) Color(0xFF1E2430) else Color.White
    val answerBg = if (isDark) Color(0xFF1A2D4F) else Color(0xFFEAF1FF)
    val answerAccent = if (isDark) Color(0xFF93C5FD) else Color(0xFF1D4ED8)
    val knowledgeBg = if (isDark) Color(0xFF16302B) else Color(0xFFE6F7F2)
    val knowledgeAccent = if (isDark) Color(0xFF6EE7B7) else Color(0xFF0E7C66)

    var showHistoryTab by remember(initialTabHistory) { mutableStateOf(initialTabHistory) }

    fun copyToClipboard(label: String, text: String, toast: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val ok = clipboard != null && runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        }.isSuccess
        onFeedback(if (ok) toast else "复制失败，剪贴板不可用")
    }

    ModalBottomSheet(
        modifier = Modifier.expandFromTap(sheet = true),
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = sheetBg,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = answerBg,
                        modifier = Modifier.size(36.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_launcher_monochrome),
                                contentDescription = null,
                                tint = answerAccent,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Column {
                        Text(
                            text = "小信箱搜题解析",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "结果自动存入本地历史 · 不自动作答提交",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = cardBg
                ) {
                    Text(
                        text = "Signal 思考模型",
                        style = MaterialTheme.typography.labelSmall,
                        color = answerAccent,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Tab Switcher: 解析 / 历史
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showHistoryTab,
                    onClick = { showHistoryTab = false },
                    label = { Text("当前解析") }
                )
                FilterChip(
                    selected = showHistoryTab,
                    onClick = { showHistoryTab = true },
                    label = { Text("历史 (${historyEntries.size})") }
                )
            }

            if (showHistoryTab) {
                if (historyEntries.isEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = cardBg,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text("暂无历史记录", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                            Text(
                                "每次识别完题目后，答案与解析会自动保存在这里",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "共 ${historyEntries.size} 条本地记录（点击查看全文）",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(onClick = onClearHistory) {
                            Text("清空历史", color = MaterialTheme.colorScheme.error)
                        }
                    }

                    historyEntries.forEach { entry ->
                        val parsed = remember(entry.explanation) { StudySolutionParser.parse(entry.explanation) }
                        val timeText = remember(entry.createdAtMillis) {
                            if (entry.createdAtMillis > 0L) {
                                Instant.ofEpochMilli(entry.createdAtMillis)
                                    .atZone(ZoneId.systemDefault())
                                    .format(historyTimeFormatter)
                            } else {
                                ""
                            }
                        }
                        Surface(
                            onClick = {
                                onOpenHistoryEntry(entry)
                                showHistoryTab = false
                            },
                            shape = RoundedCornerShape(16.dp),
                            color = cardBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = entry.pageTitle.ifBlank { "学习通练习" } +
                                            if (timeText.isNotBlank()) " · $timeText" else "",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    TextButton(
                                        onClick = { onDeleteHistoryEntry(entry.id) }
                                    ) {
                                        Text("删除", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                Text(
                                    text = entry.question.replace('\n', ' '),
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (parsed.answer.isNotBlank()) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = answerBg
                                    ) {
                                        Text(
                                            text = "参考答案：${parsed.answer}",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = answerAccent,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            } else {
                // Quick mode toggle: fast answers vs detailed explanation
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = fastAnswerMode,
                        onClick = { onFastAnswerModeChange(true) },
                        enabled = !isExplaining,
                        label = { Text("极速只看答案") }
                    )
                    FilterChip(
                        selected = !fastAnswerMode,
                        onClick = { onFastAnswerModeChange(false) },
                        enabled = !isExplaining,
                        label = { Text("带解析") }
                    )
                }

                // Quick action chips
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilledTonalButton(
                        onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            val clip = clipboard?.primaryClip
                                ?.takeIf { it.itemCount > 0 }
                                ?.getItemAt(0)
                                ?.coerceToText(context)
                                ?.toString()
                                ?.trim()
                                .orEmpty()
                            if (clip.isBlank()) {
                                onFeedback("剪贴板为空，请先复制题目")
                            } else {
                                onPasteFromClipboard(clip)
                            }
                        },
                        enabled = !isExplaining,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("粘贴题目")
                    }
                    OutlinedButton(
                        onClick = onReExtract,
                        enabled = !isExplaining,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("识别当前页")
                    }
                    if (questionText.isNotBlank()) {
                        TextButton(
                            onClick = { onQuestionTextChange("") },
                            enabled = !isExplaining
                        ) {
                            Text("清空")
                        }
                    }
                }

                OutlinedTextField(
                    value = questionText,
                    onValueChange = onQuestionTextChange,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    minLines = 3,
                    maxLines = 6,
                    label = {
                        Text(
                            if (detectedQuestionCount > 0) {
                                "当前页已抓取 $detectedQuestionCount 题（可手动裁剪）"
                            } else {
                                "当前页面提取内容（支持多题与手动裁剪）"
                            }
                        )
                    },
                    placeholder = { Text("点小信箱自动读取当前页题目，或直接粘贴练习题") }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(0.9f)
                    ) {
                        Text("收起")
                    }
                    Button(
                        onClick = onExplain,
                        enabled = !isExplaining && questionText.trim().length >= 4,
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3154D1)),
                        modifier = Modifier.weight(1.6f)
                    ) {
                        if (isExplaining) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(explainingProgress?.takeIf { it.isNotBlank() } ?: "正在分析…")
                        } else {
                            Text(if (fastAnswerMode) "极速出答案" else "生成答案与解析")
                        }
                    }
                }

                errorMessage?.let { msg ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.errorContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }

                explanationText?.let { raw ->
                    val compactAnswers = remember(raw) { StudySolutionParser.parseCompactAnswers(raw) }
                    val card = remember(raw) { StudySolutionParser.parse(raw) }

                    if (compactAnswers.isNotEmpty()) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = answerBg,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = "按原题号速查（共 ${compactAnswers.size} 题 · 仅供练习核对）",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = answerAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    compactAnswers.forEach { (num, ans) ->
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = cardBg,
                                            border = BorderStroke(1.dp, answerAccent.copy(alpha = 0.25f))
                                        ) {
                                            Row(
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(
                                                    text = num,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                    fontWeight = FontWeight.Medium
                                                )
                                                Text(
                                                    text = ans,
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = answerAccent,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    } else if (card.isStructured) {
                        if (card.answer.isNotBlank()) {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = answerBg,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(14.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "参考答案 · 仅供练习核对",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = answerAccent,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        TextButton(
                                            onClick = { copyToClipboard("参考答案", card.answer, "已复制参考答案") }
                                        ) {
                                            Text("复制答案", style = MaterialTheme.typography.labelMedium)
                                        }
                                    }
                                    Text(
                                        text = card.answer,
                                        style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp),
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDark) Color.White else Color(0xFF0F2167)
                                    )
                                }
                            }
                        }

                        if (card.knowledgePoint.isNotBlank()) {
                            SolutionSectionCard(
                                title = "核心知识点",
                                content = card.knowledgePoint,
                                containerColor = knowledgeBg,
                                titleColor = knowledgeAccent
                            )
                        }
                        if (card.approach.isNotBlank()) {
                            SolutionSectionCard(
                                title = "解题思路",
                                content = card.approach,
                                containerColor = cardBg,
                                titleColor = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (card.steps.isNotBlank()) {
                            SolutionSectionCard(
                                title = "分步解析",
                                content = card.steps,
                                containerColor = cardBg,
                                titleColor = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    } else {
                        SolutionSectionCard(
                            title = "当前页题目解析",
                            content = card.rawFallback.ifBlank { raw },
                            containerColor = cardBg,
                            titleColor = MaterialTheme.colorScheme.primary
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = (explanationMeta.orEmpty().ifBlank { "Signal 思考模型" }) + " · 已存历史",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = { copyToClipboard("答案与解析", raw, "已复制全部解析") }
                        ) {
                            Text("复制全部")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SolutionSectionCard(
    title: String,
    content: String,
    containerColor: Color,
    titleColor: Color
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                color = titleColor,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = content,
                style = MaterialTheme.typography.bodyMedium,
                lineHeight = 22.sp
            )
        }
    }
}
