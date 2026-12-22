package com.signalbox.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.domain.service.StudyPageGuard
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

private const val XUEXITONG_LOGIN_URL =
    "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com"
private const val XUEXITONG_HOME_URL = "https://i.chaoxing.com/base"

private const val JS_PAGE_GUARD_PROBE = """
(function() {
  var title = document.title || '';
  var snippet = '';
  try {
    snippet = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 400) : '';
  } catch (e) {}
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try {
        var doc = frames[i].contentDocument;
        if (!doc) continue;
        if (doc.title) title += ' ' + doc.title;
        if (doc.body && doc.body.innerText) {
          snippet += ' ' + doc.body.innerText.slice(0, 200);
        }
      } catch (e2) {}
    }
  } catch (e3) {}
  return JSON.stringify({ title: title, snippet: snippet.slice(0, 900) });
})();
"""

// Read-only single-question extractor: prefers user text selection, else first visible question block.
private const val JS_EXTRACT_SINGLE_QUESTION = """
(function() {
  function readFromDoc(doc, win) {
    try {
      var sel = win && win.getSelection ? String(win.getSelection() || '').trim() : '';
      if (sel.length >= 4) return sel;
    } catch (e) {}
    return '';
  }
  function firstQuestionInDoc(doc) {
    if (!doc) return '';
    var selectors = ['.questionLi', '.TiMu', '.mark_item', '[data-questionid]', '.singleQuesId', '.Zy_TItle'];
    for (var s = 0; s < selectors.length; s++) {
      var nodes = doc.querySelectorAll(selectors[s]);
      for (var i = 0; i < nodes.length; i++) {
        var el = nodes[i];
        var rect = el.getBoundingClientRect ? el.getBoundingClientRect() : null;
        if (rect && rect.height > 20 && rect.bottom > 0 && rect.top < (window.innerHeight || 1200) * 1.3) {
          var txt = (el.innerText || '').trim();
          if (txt.length >= 6) return txt;
        }
      }
    }
    return '';
  }
  var text = readFromDoc(document, window);
  if (!text) {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try {
        var fd = frames[i].contentDocument;
        var fw = frames[i].contentWindow;
        if (!fd) continue;
        text = readFromDoc(fd, fw);
        if (text) break;
      } catch (e) {}
    }
  }
  if (!text) text = firstQuestionInDoc(document);
  if (!text) {
    var frames2 = document.querySelectorAll('iframe');
    for (var j = 0; j < frames2.length; j++) {
      try {
        var fd2 = frames2[j].contentDocument;
        if (!fd2) continue;
        text = firstQuestionInDoc(fd2);
        if (text) break;
      } catch (e) {}
    }
  }
  if (!text && document.body && document.body.innerText) {
    text = document.body.innerText.trim().slice(0, 800);
  }
  return text.slice(0, 2500);
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XuexitongLoginDialog(
    clearExistingCookies: Boolean = false,
    browseMode: Boolean = false,
    studyAssistantSettings: StudyAssistantSettings = StudyAssistantSettings(),
    studyAssistantClient: StudyAssistantClient? = null,
    onOpenStudySettings: () -> Unit = {},
    onLoginSuccess: (cookieHeader: String) -> Unit,
    onDismiss: () -> Unit
) {
    val latestOnLoginSuccess by rememberUpdatedState(onLoginSuccess)
    val hasTriggeredSuccess = remember { AtomicBoolean(false) }
    val isDisposed = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()

    val startUrl = if (browseMode) XUEXITONG_HOME_URL else XUEXITONG_LOGIN_URL
    var isLoading by remember { mutableStateOf(true) }
    var currentUrl by remember { mutableStateOf(startUrl) }
    var currentTitle by remember { mutableStateOf("") }
    var currentSnippet by remember { mutableStateOf("") }
    var canGoBack by remember { mutableStateOf(false) }
    var isExamPageBlocked by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    var showStudySheet by remember { mutableStateOf(false) }
    var questionDraft by remember { mutableStateOf("") }
    var explanationText by remember { mutableStateOf<String?>(null) }
    var explanationMeta by remember { mutableStateOf<String?>(null) }
    var explainError by remember { mutableStateOf<String?>(null) }
    var isExplaining by remember { mutableStateOf(false) }

    fun applyPageGuard(url: String?, title: String?, snippet: String?) {
        val examDetected = StudyPageGuard.isExamPage(url = url, title = title, bodySnippet = snippet)
        isExamPageBlocked = examDetected
        if (examDetected) {
            if (showStudySheet) {
                showStudySheet = false
            }
            if (browseMode && studyAssistantSettings.enabled) {
                statusNotice = "检测到考试页面，学习解析悬浮球已自动隐藏并禁用"
            }
        }
    }

    fun probePageGuard(webView: WebView?, url: String?) {
        if (isDisposed.get() || webView == null) return
        val effectiveUrl = url ?: currentUrl
        val quickExam = StudyPageGuard.isExamPage(effectiveUrl, webView.title, null)
        if (quickExam) {
            currentSnippet = ""
            applyPageGuard(effectiveUrl, webView.title, null)
            return
        }
        webView.evaluateJavascript(JS_PAGE_GUARD_PROBE) { raw ->
            if (isDisposed.get()) return@evaluateJavascript
            val decoded = decodeJsString(raw)
            val obj = runCatching { JSONObject(decoded) }.getOrNull()
            val probedTitle = obj?.optString("title").orEmpty().ifBlank { webView.title.orEmpty() }
            val probedSnippet = obj?.optString("snippet").orEmpty()
            currentTitle = probedTitle
            currentSnippet = probedSnippet
            applyPageGuard(effectiveUrl, probedTitle, probedSnippet)
        }
    }

    fun extractQuestionFromWebView() {
        val webView = webViewRef ?: return
        if (isDisposed.get()) return
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
            applyPageGuard(currentUrl, currentTitle, currentSnippet)
            return
        }
        explainError = null
        explanationText = null
        explanationMeta = null
        webView.evaluateJavascript(JS_EXTRACT_SINGLE_QUESTION) { raw ->
            if (isDisposed.get()) return@evaluateJavascript
            val cleaned = StudyPageGuard.sanitizeQuestionText(decodeJsString(raw))
            if (StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)) {
                currentSnippet = cleaned
                applyPageGuard(currentUrl, currentTitle, cleaned)
                return@evaluateJavascript
            }
            questionDraft = cleaned
            showStudySheet = true
        }
    }

    fun collectMergedCookies(extraUrl: String? = null): String {
        val cookieManager = CookieManager.getInstance()
        cookieManager.flush()
        val urls = buildList {
            addAll(XuexitongCookieStore.CHAOXING_COOKIE_URLS)
            if (!extraUrl.isNullOrBlank()) add(extraUrl)
        }
        val rawList = urls.map { url -> runCatching { cookieManager.getCookie(url) }.getOrNull() }
        return XuexitongCookieStore.mergeCookieStrings(*rawList.toTypedArray())
    }

    fun tryCompleteLogin(extraUrl: String?, allowOnLoginPage: Boolean): Boolean {
        if (isDisposed.get()) return false
        val merged = collectMergedCookies(extraUrl)
        if (!XuexitongCookieStore.hasAuthCookies(merged)) {
            return false
        }
        if (!allowOnLoginPage && StudyPageGuard.isLoginPage(extraUrl)) {
            return false
        }
        if (hasTriggeredSuccess.compareAndSet(false, true)) {
            latestOnLoginSuccess(merged)
            return true
        }
        return true
    }

    val showFloatingBall = browseMode &&
        studyAssistantSettings.enabled &&
        !isExamPageBlocked &&
        StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)

    LaunchedEffect(showFloatingBall) {
        if (!showFloatingBall) {
            showStudySheet = false
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = false
        )
    ) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = if (browseMode) "超星学习通" else "登录超星学习通",
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        navigationIcon = {
                            Row {
                                TextButton(onClick = onDismiss) {
                                    Text("关闭")
                                }
                                if (browseMode && canGoBack) {
                                    TextButton(onClick = { webViewRef?.goBack() }) {
                                        Text("返回")
                                    }
                                }
                            }
                        },
                        actions = {
                            if (browseMode) {
                                TextButton(onClick = onOpenStudySettings) {
                                    Text(if (studyAssistantSettings.enabled) "助手开" else "助手关")
                                }
                            }
                            FilledTonalButton(
                                onClick = {
                                    val ok = tryCompleteLogin(currentUrl, allowOnLoginPage = true)
                                    if (!ok) {
                                        statusNotice = "尚未检测到有效登录态，请在下方完成登录后再点击"
                                    }
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text(if (browseMode) "同步作业" else "已登录，立即同步")
                            }
                        }
                    )
                }
            ) { innerPadding ->
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = if (browseMode) {
                                    "仅限本页学习通浏览，不读其他 App；考试页自动隐藏学习解析悬浮球"
                                } else {
                                    "纯本地登录：仅在设备内加密保存学习通 Cookie，用于拉取未提交作业"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }

                    statusNotice?.let { notice ->
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = notice,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }

                    if (isLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }

                    BoxWithConstraints(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                    ) {
                        val density = LocalDensity.current
                        val ballSizePx = with(density) { 58.dp.toPx() }
                        val marginPx = with(density) { 16.dp.toPx() }
                        val maxWidthPx = with(density) { maxWidth.toPx() }
                        val maxHeightPx = with(density) { maxHeight.toPx() }
                        var ballOffsetX by remember(maxWidthPx) {
                            mutableFloatStateOf((maxWidthPx - ballSizePx - marginPx).coerceAtLeast(0f))
                        }
                        var ballOffsetY by remember(maxHeightPx) {
                            mutableFloatStateOf((maxHeightPx * 0.62f).coerceIn(0f, (maxHeightPx - ballSizePx).coerceAtLeast(0f)))
                        }

                        AndroidView(
                            modifier = Modifier.fillMaxSize(),
                            factory = { ctx ->
                                createSecureChaoxingWebView(
                                    context = ctx,
                                    isDisposed = isDisposed,
                                    onPageStarted = { view, url ->
                                        if (isDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = true
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        currentSnippet = ""
                                        canGoBack = view?.canGoBack() == true
                                        applyPageGuard(url ?: currentUrl, view?.title, null)
                                    },
                                    onPageFinished = { view, url ->
                                        if (isDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = false
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = view?.canGoBack() == true
                                        probePageGuard(view, url)
                                        if (!browseMode) {
                                            tryCompleteLogin(url, allowOnLoginPage = false)
                                        }
                                    },
                                    onTitleReceived = { view, title ->
                                        if (isDisposed.get()) return@createSecureChaoxingWebView
                                        currentTitle = title.orEmpty()
                                        applyPageGuard(view?.url ?: currentUrl, title, currentSnippet)
                                    },
                                    onBlockedNavigation = {
                                        if (isDisposed.get()) return@createSecureChaoxingWebView
                                        statusNotice = "已拦截非超星 HTTPS 页面跳转，保障账号安全"
                                    }
                                ).also { webView ->
                                    webViewRef = webView
                                    if (clearExistingCookies) {
                                        val cm = CookieManager.getInstance()
                                        cm.removeAllCookies {
                                            cm.flush()
                                            if (!isDisposed.get()) {
                                                webView.loadUrl(startUrl)
                                            }
                                        }
                                    } else {
                                        webView.loadUrl(startUrl)
                                    }
                                }
                            },
                            onRelease = { webView ->
                                isDisposed.set(true)
                                webViewRef = null
                                runCatching {
                                    (webView.parent as? ViewGroup)?.removeView(webView)
                                    webView.stopLoading()
                                    webView.loadUrl("about:blank")
                                    webView.webViewClient = WebViewClient()
                                    webView.webChromeClient = null
                                    webView.removeAllViews()
                                    webView.destroy()
                                }
                            }
                        )

                        if (showFloatingBall) {
                            Surface(
                                onClick = {
                                    if (!studyAssistantSettings.isReady) {
                                        onOpenStudySettings()
                                    } else {
                                        extractQuestionFromWebView()
                                    }
                                },
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shadowElevation = 8.dp,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            ballOffsetX.roundToInt(),
                                            ballOffsetY.roundToInt()
                                        )
                                    }
                                    .size(58.dp)
                                    .pointerInput(maxWidthPx, maxHeightPx) {
                                        detectDragGestures { change, dragAmount ->
                                            change.consume()
                                            val upperX = (maxWidthPx - ballSizePx).coerceAtLeast(0f)
                                            val upperY = (maxHeightPx - ballSizePx).coerceAtLeast(0f)
                                            ballOffsetX = (ballOffsetX + dragAmount.x).coerceIn(0f, upperX)
                                            ballOffsetY = (ballOffsetY + dragAmount.y).coerceIn(0f, upperY)
                                        }
                                    }
                            ) {
                                Column(
                                    modifier = Modifier.fillMaxSize(),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Text(
                                        text = "解析",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showStudySheet && showFloatingBall) {
        StudyExplainSheet(
            questionText = questionDraft,
            isExplaining = isExplaining,
            explanationText = explanationText,
            explanationMeta = explanationMeta,
            errorMessage = explainError,
            onQuestionTextChange = {
                questionDraft = it
                explainError = null
            },
            onReExtract = { extractQuestionFromWebView() },
            onExplain = {
                val client = studyAssistantClient
                if (client == null || !studyAssistantSettings.isReady) {
                    onOpenStudySettings()
                    return@StudyExplainSheet
                }
                if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
                    applyPageGuard(currentUrl, currentTitle, currentSnippet)
                    return@StudyExplainSheet
                }
                if (isExplaining) return@StudyExplainSheet
                isExplaining = true
                explainError = null
                explanationText = null
                explanationMeta = null
                scope.launch {
                    val result = client.explainQuestion(
                        accessToken = studyAssistantSettings.accessToken,
                        questionText = questionDraft
                    )
                    isExplaining = false
                    result.onSuccess { res ->
                        explanationText = res.explanation
                        val quotaHint = res.remainingToday?.let { " · 今日剩余约 $it 次" }.orEmpty()
                        explanationMeta = "模型：${res.model}$quotaHint"
                    }.onFailure { err ->
                        explainError = err.localizedMessage ?: "请求失败，请稍后重试"
                    }
                }
            },
            onDismiss = { showStudySheet = false }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StudyExplainSheet(
    questionText: String,
    isExplaining: Boolean,
    explanationText: String?,
    explanationMeta: String?,
    errorMessage: String?,
    onQuestionTextChange: (String) -> Unit,
    onReExtract: () -> Unit,
    onExplain: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "单题学习解析（glm-4-flash）",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "先划选单个题目再点球更精准；不自动作答或提交",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(onClick = onReExtract, enabled = !isExplaining) {
                    Text("重读当前题")
                }
            }

            OutlinedTextField(
                value = questionText,
                onValueChange = onQuestionTextChange,
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 6,
                label = { Text("当前提取的单题文本（可手动裁剪核对）") },
                placeholder = { Text("请在学习通页面划选题目，或在此粘贴单道练习题") }
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("收起")
                }
                Button(
                    onClick = onExplain,
                    enabled = !isExplaining && questionText.trim().length >= 4,
                    modifier = Modifier.weight(1.5f)
                ) {
                    if (isExplaining) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Text("生成解题解析")
                    }
                }
            }

            errorMessage?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            explanationText?.let { text ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 260.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        explanationMeta?.let { meta ->
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = text,
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
    }
}

private fun decodeJsString(raw: String?): String {
    if (raw.isNullOrBlank() || raw == "null") return ""
    return runCatching {
        val parsed = JSONTokener(raw).nextValue()
        if (parsed == null || parsed == JSONObject.NULL) "" else parsed.toString()
    }.getOrDefault("")
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSecureChaoxingWebView(
    context: android.content.Context,
    isDisposed: AtomicBoolean,
    onPageStarted: (WebView?, String?) -> Unit,
    onPageFinished: (WebView?, String?) -> Unit,
    onTitleReceived: (WebView?, String?) -> Unit,
    onBlockedNavigation: () -> Unit
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW

        val cookieManager = CookieManager.getInstance()
        cookieManager.setAcceptCookie(true)
        cookieManager.setAcceptThirdPartyCookies(this, true)

        webChromeClient = object : WebChromeClient() {
            override fun onReceivedTitle(view: WebView?, title: String?) {
                if (isDisposed.get()) return
                super.onReceivedTitle(view, title)
                onTitleReceived(view, title)
            }
        }

        webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean {
                if (isDisposed.get()) return true
                val targetUrl = request?.url?.toString().orEmpty()
                if (!XuexitongSyncClient.isAllowedChaoxingHttpsUrl(targetUrl)) {
                    onBlockedNavigation()
                    return true
                }
                return false
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (isDisposed.get()) return
                super.onPageStarted(view, url, favicon)
                onPageStarted(view, url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (isDisposed.get()) return
                super.onPageFinished(view, url)
                onPageFinished(view, url)
            }
        }
    }
}
