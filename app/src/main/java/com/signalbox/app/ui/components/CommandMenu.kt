package com.signalbox.app.ui.components

import android.content.res.Configuration
import android.view.KeyEvent as AndroidKey
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.signalbox.app.ui.theme.LocalReducedMotion

private val MainInk = Color(0xFFF4F4F5)
private val IconInk = Color(0xFFC2C3C6)
private val QuietInk = Color(0xFF999BA1)
private val Panel = Color(0xFF1F2023)
private val Highlight = Color(0xFF35363A)

internal enum class Command(
    val group: String, val title: String, val glyph: Glyph?, val key: Int, val shortcut: String,
    val keywords: String
) {
    NEW("快速操作", "新建待办", Glyph.ADD, AndroidKey.KEYCODE_N, "N", "添加 创建 new"),
    IMPORT("快速操作", "导入通知", Glyph.IMPORT, AndroidKey.KEYCODE_I, "I", "粘贴 截图 小Q QQ 微信 OCR TXT import"),
    NAME("快速操作", "作业命名", Glyph.FILE, AndroidKey.KEYCODE_M, "M", "文件 模板 name"),
    COURSES("学习与提醒", "学习通", Glyph.STUDY, AndroidKey.KEYCODE_L, "L", "同步 课程 超星 浏览"),
    NOTIFICATIONS("学习与提醒", "通知与提醒", Glyph.BELL, AndroidKey.KEYCODE_R, "R", "监听 权限 后台 reminder"),
    COMPLETED("个人", "显示已完成", Glyph.LIST, AndroidKey.KEYCODE_D, "D", "筛选 待办 清单"),
    SETTINGS("个人", "个人设置", null, AndroidKey.KEYCODE_COMMA, ",", "偏好 助手 账号 settings");

    fun matches(query: String, showCompleted: Boolean) =
        "${label(showCompleted)} $group $keywords".contains(query.trim(), ignoreCase = true)

    fun label(showCompleted: Boolean) =
        if (this == COMPLETED && showCompleted) "隐藏已完成" else title
}

@Composable
internal fun CommandMenu(
    showCompleted: Boolean,
    initial: String,
    onCommand: (Command) -> Unit,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val view = LocalView.current
        LaunchedEffect(view) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = false
                isAppearanceLightNavigationBars = false
            }
        }
        CommandSurface(showCompleted, initial, onCommand, onDismiss)
    }
}

@Composable
internal fun CommandSurface(
    showCompleted: Boolean,
    initial: String,
    onCommand: (Command) -> Unit,
    onDismiss: () -> Unit
) {
    val reduced = LocalReducedMotion.current
    var open by rememberSaveable { mutableStateOf(true) }
    var dragging by remember { mutableStateOf(false) }
    var fusion by remember { mutableFloatStateOf(if (reduced) 1f else 0f) }
    val panelVisible by remember { derivedStateOf { fusion > 0.44f } }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }
    LaunchedEffect(open, dragging, reduced) {
        if (dragging) return@LaunchedEffect
        val target = if (open) 1f else 0f
        if (reduced) fusion = target
        else animate(fusion, target, animationSpec = tween(520, easing = SingleRebound)) { value, _ ->
            if (!dragging) fusion = value
        }
    }

    var search by rememberSaveable { mutableStateOf("") }
    var selectedIndex by remember { mutableIntStateOf(0) }
    val matches = remember(search, showCompleted) {
        Command.entries.filter { it.matches(search, showCompleted) }
    }
    fun clearOrDismiss() {
        if (search.isEmpty()) onDismiss() else {
            search = ""
            selectedIndex = 0
        }
    }
    fun runSelected() {
        matches.getOrNull(selectedIndex)?.let(onCommand)
    }

    val searchFocus = remember { FocusRequester() }
    val hardwareKeyboard = LocalConfiguration.current.keyboard == Configuration.KEYBOARD_QWERTY
    LaunchedEffect(panelVisible) {
        if (!panelVisible) keyboard?.hide()
        if (panelVisible && hardwareKeyboard) searchFocus.requestFocus() else focus.requestFocus()
    }
    BoxWithConstraints(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val key = event.nativeKeyEvent
            if (key.action != AndroidKey.ACTION_DOWN) return@onPreviewKeyEvent false
            if (key.isCtrlPressed || key.isMetaPressed) {
                if (key.keyCode == AndroidKey.KEYCODE_K) {
                    onDismiss()
                    return@onPreviewKeyEvent true
                }
                val command = Command.entries.find { it.key == key.keyCode }
                    ?: return@onPreviewKeyEvent false
                onCommand(command)
                return@onPreviewKeyEvent true
            }
            when {
                key.keyCode == AndroidKey.KEYCODE_ESCAPE -> clearOrDismiss()
                !panelVisible || matches.isEmpty() -> return@onPreviewKeyEvent false
                key.keyCode == AndroidKey.KEYCODE_DPAD_DOWN ->
                    selectedIndex = (selectedIndex + 1) % matches.size
                key.keyCode == AndroidKey.KEYCODE_DPAD_UP ->
                    selectedIndex = (selectedIndex + matches.lastIndex) % matches.size
                key.keyCode == AndroidKey.KEYCODE_ENTER || key.keyCode == AndroidKey.KEYCODE_NUMPAD_ENTER ->
                    runSelected()
                else -> return@onPreviewKeyEvent false
            }
            true
        }.focusRequester(focus).focusable()
    ) {
        val density = LocalDensity.current.density
        val wallpaper = remember(constraints, density) {
            CommandWallpaper(constraints.maxWidth.toFloat(), constraints.maxHeight.toFloat(), density)
        }
        Box(Modifier.matchParentSize()
            .drawBehind { drawContext.canvas.nativeCanvas.drawPaint(wallpaper.paint) }
            .clickable(
                interactionSource = null, indication = null, onClickLabel = "关闭命令菜单", onClick = onDismiss
            ))
        BoxWithConstraints(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding().padding(horizontal = 16.dp),
            contentAlignment = Alignment.TopCenter
        ) {
            val compact = maxHeight < 370.dp
            val inset = ((maxHeight - 570.dp) / 2).coerceAtLeast(0.dp)
            Column(
                Modifier.widthIn(max = 408.dp).fillMaxWidth().padding(top = inset, bottom = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (!compact || !panelVisible) {
                    CommandGlass(
                        wallpaper = wallpaper,
                        position = { fusion },
                        onToggle = { open = !open },
                        onCreate = { onCommand(Command.NEW) },
                        onDrag = { change ->
                            dragging = true
                            fusion = (fusion + change).coerceIn(0f, 1f)
                        },
                        onRelease = {
                            open = fusion >= 0.52f
                            dragging = false
                        }
                    )
                }
                if (panelVisible) {
                    CommandPanel(
                        modifier = Modifier.weight(1f, fill = false).graphicsLayer {
                            alpha = ((fusion - 0.44f) / 0.56f).coerceIn(0f, 1f)
                            translationY = (1f - fusion) * (-12).dp.toPx()
                            scaleX = 0.94f + 0.06f * fusion
                            scaleY = scaleX
                        },
                        initial = initial,
                        searchFocus = searchFocus,
                        query = search,
                        update = { search = it; selectedIndex = 0 },
                        matches = matches,
                        showCompleted = showCompleted,
                        active = selectedIndex,
                        onSelect = onCommand,
                        onSearch = ::runSelected,
                        onEscape = ::clearOrDismiss
                    )
                }
            }
        }
    }
}

@Composable
private fun CommandPanel(
    modifier: Modifier,
    initial: String,
    query: String,
    update: (String) -> Unit,
    matches: List<Command>,
    showCompleted: Boolean,
    active: Int,
    onSelect: (Command) -> Unit,
    onSearch: () -> Unit,
    onEscape: () -> Unit,
    searchFocus: FocusRequester
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier.fillMaxWidth()
            .dropShadow(shape, Shadow(28.dp, Color(0x72000000), offset = DpOffset(0.dp, 14.dp)))
            .clip(shape).background(Panel)
            .drawWithCache {
                val glint = Brush.horizontalGradient(listOf(Color.Transparent, Color(0x72FFFFFF), Color.Transparent))
                onDrawBehind { drawLine(glint, Offset(0f, 0.5f), Offset(size.width, 0.5f), 1f) }
            }
            .semantics { paneTitle = "命令菜单" }
            // Empty spaces in the panel must not dismiss it through the backdrop.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 17.dp, end = 6.dp).heightIn(min = 54.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SignalIcon(Glyph.SEARCH, Modifier.size(19.dp), IconInk)
            BasicTextField(
                value = query, onValueChange = update, singleLine = true,
                modifier = Modifier.weight(1f).padding(start = 11.dp).focusRequester(searchFocus)
                    .semantics { contentDescription = "搜索命令" },
                textStyle = TextStyle(fontSize = 16.sp, color = MainInk),
                cursorBrush = SolidColor(MainInk),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                decorationBox = { field ->
                    Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) Text("搜索命令…", color = QuietInk, fontSize = 16.sp)
                        field()
                    }
                }
            )
            Box(Modifier.size(44.dp).clip(CircleShape).springClick(onClick = onEscape),
                contentAlignment = Alignment.Center) {
                Text(if (query.isEmpty()) "Esc" else "清空", color = QuietInk, fontSize = 12.sp)
            }
        }
        val scroll = rememberScrollState()
        LaunchedEffect(active, query) {
            if (active == 0) scroll.scrollTo(0)
        }
        Column(Modifier.weight(1f, fill = false).verticalScroll(scroll)
            .padding(bottom = 10.dp)) {
            if (matches.isEmpty()) {
                Text("没有匹配的命令", Modifier.padding(horizontal = 18.dp, vertical = 22.dp),
                    color = QuietInk, fontSize = 14.sp)
            }
            matches.forEachIndexed { index, command ->
                if (command.group != matches.getOrNull(index - 1)?.group) {
                    Text(command.group, Modifier.padding(start = 18.dp, top = if (index == 0) 3.dp else 14.dp, bottom = 5.dp)
                        .semantics { heading() }, color = QuietInk, fontWeight = FontWeight.Medium,
                        fontSize = 12.sp, lineHeight = 16.sp)
                }
                key(command) {
                    val requester = remember { BringIntoViewRequester() }
                    val picked = active == index
                    LaunchedEffect(picked, query) {
                        if (picked && index > 0) requester.bringIntoView()
                    }
                    val interaction = remember { MutableInteractionSource() }
                    val pressed by interaction.collectIsPressedAsState()
                    Row(
                        Modifier.padding(horizontal = 6.dp).fillMaxWidth().heightIn(min = 40.dp)
                            .bringIntoViewRequester(requester).clip(RoundedCornerShape(10.dp))
                            .background(if (picked || pressed) Highlight else Color.Transparent)
                            .semantics { selected = picked }
                            .clickable(interactionSource = interaction, indication = null,
                                role = Role.Button) { onSelect(command) }
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (command.glyph == null) {
                            Box(Modifier.size(19.dp).background(
                                Brush.linearGradient(listOf(Color(0xFFFFB576), Color(0xFFB05465))), CircleShape
                            ).clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                                Text(initial, color = Color.White, fontSize = 11.sp, lineHeight = 13.sp,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        } else {
                            SignalIcon(command.glyph, Modifier.size(19.dp), IconInk)
                        }
                        Text(command.label(showCompleted), Modifier.weight(1f).padding(horizontal = 11.dp),
                            color = MainInk, fontSize = 15.sp, lineHeight = 20.sp)
                        Text("Ctrl  ${command.shortcut}", color = QuietInk, fontSize = 12.sp)
                    }
                }
            }
        }
    }
}
