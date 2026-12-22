package com.signalbox.app.ui.components

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.domain.service.StudyPageGuard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean

private const val XUEXITONG_LOGIN_URL =
    "https://passport2.chaoxing.com/mlogin?loginType=1&newversion=true&fid=&refer=https%3A%2F%2Fi.mooc.chaoxing.com"
private const val XUEXITONG_HOME_URL = "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courses/list"
private const val XUEXITONG_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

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
  function readSelection(win) {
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
  var text = readSelection(window);
  if (!text) {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try {
        var fd = frames[i].contentDocument;
        var fw = frames[i].contentWindow;
        if (!fd) continue;
        text = readSelection(fw);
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
    val context = LocalContext.current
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

    var floatingMode by remember(studyAssistantSettings.defaultMode) {
        mutableStateOf(studyAssistantSettings.defaultMode)
    }
    var floatingHint by remember { mutableStateOf<String?>(null) }
    var hintTick by remember { mutableIntStateOf(0) }

    var showStudySheet by remember { mutableStateOf(false) }
    var questionDraft by remember { mutableStateOf("") }
    var explanationText by remember { mutableStateOf<String?>(null) }
    var explanationMeta by remember { mutableStateOf<String?>(null) }
    var explainError by remember { mutableStateOf<String?>(null) }
    var isExplaining by remember { mutableStateOf(false) }
    var explainRequestId by remember { mutableIntStateOf(0) }

    fun showHint(msg: String) {
        floatingHint = msg
        hintTick++
    }

    LaunchedEffect(hintTick) {
        if (floatingHint != null) {
            delay(2_200L)
            floatingHint = null
        }
    }

    fun applyPageGuard(url: String?, title: String?, snippet: String?) {
        val examDetected = StudyPageGuard.isExamPage(url = url, title = title, bodySnippet = snippet)
        isExamPageBlocked = examDetected
        if (examDetected) {
            explainRequestId++
            isExplaining = false
            showStudySheet = false
            if (browseMode && studyAssistantSettings.enabled) {
                statusNotice = "当前为考试页，小信箱悬浮球已自动隐藏"
            }
        }
    }

    fun probePageGuard(webView: WebView?, url: String?) {
        if (isDisposed.get() || webView == null) return
        val effectiveUrl = url ?: currentUrl
        if (StudyPageGuard.isExamPage(effectiveUrl, webView.title, null)) {
            currentSnippet = ""
            applyPageGuard(effectiveUrl, webView.title, null)
            return
        }
        webView.evaluateJavascript(JS_PAGE_GUARD_PROBE) { raw ->
            if (isDisposed.get()) return@evaluateJavascript
            val obj = runCatching { JSONObject(decodeJsString(raw)) }.getOrNull()
            val probedTitle = obj?.optString("title").orEmpty().ifBlank { webView.title.orEmpty() }
            val probedSnippet = obj?.optString("snippet").orEmpty()
            currentTitle = probedTitle
            currentSnippet = probedSnippet
            applyPageGuard(effectiveUrl, probedTitle, probedSnippet)
        }
    }

    fun requestExplain(rawQuestion: String) {
        val client = studyAssistantClient
        if (client == null || !studyAssistantSettings.isReady) {
            onOpenStudySettings()
            return
        }
        val cleaned = StudyPageGuard.sanitizeQuestionText(rawQuestion)
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet) ||
            StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)
        ) {
            applyPageGuard(currentUrl, currentTitle, cleaned)
            return
        }
        if (cleaned.length < 4) {
            explainError = "未读取到完整题干，请划选题目或点「粘贴题目」"
            return
        }
        val reqId = ++explainRequestId
        isExplaining = true
        explainError = null
        explanationText = null
        explanationMeta = null
        scope.launch {
            val result = client.explainQuestion(questionText = cleaned)
            if (isDisposed.get() || reqId != explainRequestId) return@launch
            isExplaining = false
            result.onSuccess { res ->
                explanationText = res.explanation
                explanationMeta = res.model.ifBlank { "Signal 思考模型" }
                showHint("AI 分析完成")
            }.onFailure { err ->
                explainError = err.localizedMessage ?: "网络较慢，请稍后重试"
            }
        }
    }

    fun extractQuestionFromWebView(autoExplain: Boolean = true) {
        val webView = webViewRef ?: return
        if (isDisposed.get()) return
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
            applyPageGuard(currentUrl, currentTitle, currentSnippet)
            return
        }
        explainRequestId++
        isExplaining = false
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
            if (autoExplain) {
                if (cleaned.length >= 4) {
                    showHint("已读取题目，正在解析…")
                    requestExplain(cleaned)
                } else {
                    explainError = "未读取到完整题干，请划选题目或点「粘贴题目」"
                }
            }
        }
    }

    fun openPasteSheet() {
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
            applyPageGuard(currentUrl, currentTitle, currentSnippet)
            return
        }
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        val clip = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            ?.trim()
            .orEmpty()
        explainRequestId++
        isExplaining = false
        explainError = null
        explanationText = null
        explanationMeta = null
        if (clip.isNotBlank()) {
            val cleaned = StudyPageGuard.sanitizeQuestionText(clip)
            if (StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)) {
                showHint("检测到考试内容，已拒绝填入")
                return
            }
            questionDraft = cleaned
            showHint("剪贴板已填入，点击生成解析")
        }
        showStudySheet = true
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

    val showFloatingWidget = browseMode &&
        studyAssistantSettings.enabled &&
        !isExamPageBlocked &&
        StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)

    LaunchedEffect(showFloatingWidget) {
        if (!showFloatingWidget) {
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
                                    "点击小信箱打开解析 · 长按更多操作 · 考试页自动隐藏"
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
                        val maxWidthPx = with(density) { maxWidth.toPx() }
                        val maxHeightPx = with(density) { maxHeight.toPx() }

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

                        if (showFloatingWidget) {
                            StudyMailboxFloatingWidget(
                                settings = studyAssistantSettings,
                                mode = floatingMode,
                                maxWidthPx = maxWidthPx,
                                maxHeightPx = maxHeightPx,
                                onModeChange = { floatingMode = it },
                                onOpenExtractSheet = { extractQuestionFromWebView() },
                                onOpenPasteSheet = { openPasteSheet() },
                                onOpenSettings = onOpenStudySettings,
                                onFeedback = ::showHint
                            )
                        }

                        FloatingHintBanner(
                            message = floatingHint,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                        )
                    }
                }
            }
        }
    }

    if (showStudySheet && showFloatingWidget) {
        StudyExplainSheet(
            questionText = questionDraft,
            isExplaining = isExplaining,
            explanationText = explanationText,
            explanationMeta = explanationMeta,
            errorMessage = explainError,
            onQuestionTextChange = {
                explainRequestId++
                isExplaining = false
                questionDraft = it
                explainError = null
            },
            onReExtract = { extractQuestionFromWebView(autoExplain = true) },
            onPasteFromClipboard = { clip ->
                val cleaned = StudyPageGuard.sanitizeQuestionText(clip)
                if (StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)) {
                    explainError = "检测到考试内容，已拒绝解析"
                    return@StudyExplainSheet
                }
                explainRequestId++
                isExplaining = false
                questionDraft = cleaned
                explainError = null
                explanationText = null
                showHint("剪贴板已填入，点击生成解析")
            },
            onExplain = { requestExplain(questionDraft) },
            onFeedback = ::showHint,
            onDismiss = {
                explainRequestId++
                isExplaining = false
                showStudySheet = false
            }
        )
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
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        settings.userAgentString = XUEXITONG_MOBILE_UA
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
