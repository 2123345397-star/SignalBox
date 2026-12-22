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
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.signalbox.app.R
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.domain.service.StudySolutionParser
import kotlinx.coroutines.delay
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 苹果磨砂玻璃风格应用内小信箱悬浮组件（仅限于 SignalBox 内置学习通 WebView）。
 * 支持三模式（小球 / 工具栏 / 隐藏）、拖动贴边、闲置半透明、双击切模式、长按菜单、向边缘滑隐藏。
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
        mode == FloatingBallMode.HIDDEN -> 0.62f
        isIdleDimmed -> settings.opacity.coerceAtMost(0.36f)
        else -> settings.opacity
    }
    val animatedAlpha by animateFloatAsState(
        targetValue = targetAlpha,
        animationSpec = tween(220),
        label = "floatingBallAlpha"
    )

    // Apple-inspired translucent frosted glass palette
    val glassBg = if (isDark) Color(0xFF1C2029) else Color(0xFFFDFEFF)
    val glassBorder = if (isDark) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.88f)
    val iconTint = if (isDark) Color(0xFFE6EEFF) else Color(0xFF3154D1)
    val textColor = if (isDark) Color(0xFFF1F5F9) else Color(0xFF182032)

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
                    onFeedback("点击小信箱打开解析")
                },
                shape = shape,
                color = iconTint.copy(alpha = 0.82f),
                shadowElevation = 4.dp,
                modifier = Modifier
                    .offset { IntOffset(handleX.roundToInt(), handleY.roundToInt()) }
                    .alpha(animatedAlpha)
                    .size(width = 10.dp, height = 64.dp)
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
            val barWidthPx = with(density) { 246.dp.toPx() }
            val barHeightPx = with(density) { 46.dp.toPx() }
            val barX = if (dockedRight) {
                (maxWidthPx - barWidthPx - marginPx).coerceAtLeast(marginPx)
            } else {
                marginPx
            }
            val barY = animatedY.coerceIn(marginPx, (maxHeightPx - barHeightPx - bottomSafePx).coerceAtLeast(marginPx))

            Surface(
                shape = RoundedCornerShape(23.dp),
                color = glassBg,
                border = BorderStroke(1.dp, glassBorder),
                shadowElevation = 10.dp,
                modifier = Modifier
                    .offset { IntOffset(barX.roundToInt(), barY.roundToInt()) }
                    .alpha(animatedAlpha)
                    .height(46.dp)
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
                        color = iconTint.copy(alpha = if (isDark) 0.2f else 0.12f),
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_launcher_monochrome),
                                contentDescription = "小信箱",
                                tint = iconTint,
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                    ToolbarActionText("读题", textColor) {
                        interactionTick++
                        onOpenExtractSheet()
                    }
                    ToolbarActionText("粘贴", textColor) {
                        interactionTick++
                        onOpenPasteSheet()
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
                Surface(
                    shape = CircleShape,
                    color = glassBg,
                    border = BorderStroke(1.2.dp, glassBorder),
                    shadowElevation = 10.dp,
                    modifier = Modifier
                        .alpha(animatedAlpha)
                        .size(ballDp)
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
                            tint = iconTint,
                            modifier = Modifier.size(ballDp * 0.82f)
                        )
                    }
                }

                DropdownMenu(
                    expanded = showQuickMenu,
                    onDismissRequest = { showQuickMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("读取当前题") },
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
                        text = { Text("悬浮球设置") },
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudyExplainSheet(
    questionText: String,
    isExplaining: Boolean,
    explanationText: String?,
    explanationMeta: String?,
    errorMessage: String?,
    onQuestionTextChange: (String) -> Unit,
    onReExtract: () -> Unit,
    onPasteFromClipboard: (String) -> Unit,
    onExplain: () -> Unit,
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

    fun copyToClipboard(label: String, text: String, toast: String) {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val ok = clipboard != null && runCatching {
            clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
        }.isSuccess
        onFeedback(if (ok) toast else "复制失败，剪贴板不可用")
    }

    ModalBottomSheet(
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
                            text = "粘贴或读取单题 · 不自动作答提交",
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
                    Text("读当前题")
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
                label = { Text("题目内容（支持复制粘贴或裁剪）") },
                placeholder = { Text("复制题目后点「粘贴题目」，或直接在此输入单道练习题") }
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
                        Text("正在分析…")
                    } else {
                        Text("生成答案与解析")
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
                val card = remember(raw) { StudySolutionParser.parse(raw) }

                if (card.isStructured) {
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
                        title = "解答与解析",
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
                        text = explanationMeta.orEmpty().ifBlank { "Signal 思考模型" },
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
