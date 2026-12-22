package com.signalbox.app.ui.components

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
import androidx.compose.runtime.collectAsState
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.SignalBoxApp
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
    "https://passport2.chaoxing.com/mlogin?loginType=1&newversion=true&fid=&refer=https%3A%2F%2Fi.chaoxing.com%2Fbase"
private const val XUEXITONG_OFFICIAL_HOME_URL = "https://i.chaoxing.com/base"
private const val XUEXITONG_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

// Toggleable pure-layout CSS for adapting official Chaoxing pages (including PC sidebars/iframes) to phone screen.
private const val JS_APPLY_MOBILE_FIT = """
(function() {
  try {
    var head = document.head || document.documentElement;
    var vp = document.querySelector('meta[name="viewport"]');
    if (!vp) {
      vp = document.createElement('meta');
      vp.name = 'viewport';
      head.appendChild(vp);
    }
    vp.content = 'width=device-width, initial-scale=1.0, maximum-scale=4.0, user-scalable=yes';
    if (!document.getElementById('sb-mobile-fit')) {
      var st = document.createElement('style');
      st.id = 'sb-mobile-fit';
      st.textContent =
        'html,body{max-width:100vw!important;overflow-x:hidden!important;-webkit-text-size-adjust:100%!important;}' +
        'img,video,svg{max-width:100%!important;height:auto!important;}' +
        'table{max-width:100%!important;display:block!important;overflow-x:auto!important;}' +
        'iframe{max-width:100%!important;}' +
        '.leftSide,.left-nav,.nav_side,.sidebar,.sideNav{width:auto!important;max-width:100%!important;position:static!important;float:none!important;}' +
        '.main,.rightSide,.content,.wrapper,.center,.boxscroll,.workList,.questionLi,.TiMu,.mark_table{max-width:100%!important;min-width:0!important;width:auto!important;margin-left:0!important;padding-left:8px!important;padding-right:8px!important;box-sizing:border-box!important;}';
      head.appendChild(st);
    }
  } catch (e) {}
})();
"""

private const val JS_REMOVE_MOBILE_FIT = """
(function() {
  try {
    var el = document.getElementById('sb-mobile-fit');
    if (el && el.parentNode) el.parentNode.removeChild(el);
    var vp = document.querySelector('meta[name="viewport"]');
    if (vp) vp.content = 'width=1200, initial-scale=0.35, maximum-scale=4.0, user-scalable=yes';
  } catch (e) {}
})();
"""

private const val JS_PAGE_GUARD_PROBE = """
(function() {
  var title = document.title || '';
  var snippet = '';
  try {
    snippet = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 450) : '';
  } catch (e) {}
  try {
    var frames = document.querySelectorAll('iframe');
    for (var i = 0; i < frames.length; i++) {
      try {
        var doc = frames[i].contentDocument;
        if (!doc) continue;
        if (doc.title) title += ' ' + doc.title;
        if (doc.body && doc.body.innerText) {
          snippet += ' ' + doc.body.innerText.slice(0, 220);
        }
      } catch (e2) {}
    }
  } catch (e3) {}
  return JSON.stringify({ title: title, snippet: snippet.slice(0, 950) });
})();
"""

// Viewport-first read-only extractor: user selection > up to 6 visible question blocks near viewport > clipped page text.
private const val JS_EXTRACT_PAGE_QUESTIONS = """
(function() {
  function readSelection(win) {
    try {
      var sel = win && win.getSelection ? String(win.getSelection() || '').trim() : '';
      if (sel.length >= 4) return sel;
    } catch (e) {}
    return '';
  }
  function collectViewportQuestions(doc, win, out, seen) {
    if (!doc) return;
    var vh = (win && win.innerHeight) ? win.innerHeight : 900;
    var selectors = ['.questionLi', '.TiMu', '.mark_item', '[data-questionid]', '.singleQuesId', '.Zy_TItle'];
    for (var s = 0; s < selectors.length; s++) {
      var nodes = doc.querySelectorAll(selectors[s]);
      if (nodes.length === 0) continue;
      for (var i = 0; i < nodes.length; i++) {
        var r = nodes[i].getBoundingClientRect ? nodes[i].getBoundingClientRect() : null;
        if (!r || r.bottom < -120 || r.top > vh * 1.8) continue;
        var txt = (nodes[i].innerText || '').trim();
        if (txt.length >= 6 && !seen[txt]) {
          seen[txt] = true;
          out.push(txt.slice(0, 900));
        }
        if (out.length >= 6) return;
      }
      if (out.length === 0) {
        for (var k = 0; k < nodes.length; k++) {
          var t2 = (nodes[k].innerText || '').trim();
          if (t2.length >= 6 && !seen[t2]) {
            seen[t2] = true;
            out.push(t2.slice(0, 900));
          }
          if (out.length >= 6) return;
        }
      }
      if (out.length > 0) return;
    }
  }
  var sel = readSelection(window);
  if (!sel) {
    var f0 = document.querySelectorAll('iframe');
    for (var i = 0; i < f0.length; i++) {
      try {
        sel = readSelection(f0[i].contentWindow);
        if (sel) break;
      } catch (e) {}
    }
  }
  if (sel) return sel.slice(0, 3500);

  var blocks = [];
  var seen = {};
  collectViewportQuestions(document, window, blocks, seen);
  var frames = document.querySelectorAll('iframe');
  for (var j = 0; j < frames.length; j++) {
    try {
      collectViewportQuestions(frames[j].contentDocument, frames[j].contentWindow, blocks, seen);
    } catch (e) {}
    if (blocks.length >= 6) break;
  }
  if (blocks.length > 0) {
    return blocks.join('\n\n---\n\n').slice(0, 3500);
  }
  var raw = '';
  try {
    if (document.body && document.body.innerText) raw = document.body.innerText.trim();
  } catch (e) {}
  return raw.slice(0, 3200);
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
    val app = context.applicationContext as SignalBoxApp
    val historyEntries by app.studyHistoryStore.historyState.collectAsState()
    val latestOnLoginSuccess by rememberUpdatedState(onLoginSuccess)
    val hasTriggeredSuccess = remember { AtomicBoolean(false) }
    val isDisposed = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()

    val startUrl = if (browseMode) XUEXITONG_OFFICIAL_HOME_URL else XUEXITONG_LOGIN_URL
    var isLoading by remember { mutableStateOf(true) }
    var webErrorMessage by remember { mutableStateOf<String?>(null) }
    var mobileFitEnabled by remember { mutableStateOf(false) }
    var currentUrl by remember(browseMode) { mutableStateOf(startUrl) }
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
    var openSheetOnHistory by remember { mutableStateOf(false) }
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

    fun syncStoredCookiesIntoWebView() {
        val stored = app.xuexitongCookieStore.getCookie().orEmpty()
        if (stored.isBlank()) return
        runCatching {
            val cm = CookieManager.getInstance()
            cm.setAcceptCookie(true)
            val pairs = stored.split(';').map { it.trim() }.filter { '=' in it }
            for (domainUrl in XuexitongCookieStore.CHAOXING_COOKIE_URLS) {
                for (pair in pairs) {
                    cm.setCookie(domainUrl, "$pair; Domain=.chaoxing.com; Path=/; Secure")
                }
            }
            cm.flush()
        }
    }

    fun applyLayoutMode(view: WebView?, fitPhone: Boolean) {
        if (view == null) return
        view.evaluateJavascript(
            if (fitPhone) JS_APPLY_MOBILE_FIT else JS_REMOVE_MOBILE_FIT,
            null
        )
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
            if (isDisposed.get() || webViewRef !== webView) return@evaluateJavascript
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
        val cleaned = StudyPageGuard.sanitizeQuestionText(rawQuestion, maxChars = 3500)
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet) ||
            StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)
        ) {
            applyPageGuard(currentUrl, currentTitle, cleaned)
            return
        }
        if (cleaned.length < 4) {
            explainError = "未读取到完整题目，请划选或点「粘贴题目」"
            return
        }
        val reqId = ++explainRequestId
        isExplaining = true
        explainError = null
        explanationText = null
        explanationMeta = null
        val savedTitle = currentTitle.ifBlank { "学习通练习" }
        scope.launch {
            val result = client.explainQuestion(questionText = cleaned)
            if (isDisposed.get() || reqId != explainRequestId) return@launch
            isExplaining = false
            result.onSuccess { res ->
                explanationText = res.explanation
                explanationMeta = res.model.ifBlank { "Signal 思考模型" }
                app.studyHistoryStore.addEntry(
                    question = cleaned,
                    explanation = res.explanation,
                    pageTitle = savedTitle
                )
                showHint("AI 分析完成，已存历史")
            }.onFailure { err ->
                explainError = err.localizedMessage ?: "分析超时，请先划选单题再试"
            }
        }
    }

    fun extractPageAndExplain(autoExplain: Boolean = true) {
        val webView = webViewRef ?: return
        if (isDisposed.get()) return
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
            applyPageGuard(currentUrl, currentTitle, currentSnippet)
            return
        }
        openSheetOnHistory = false
        explainRequestId++
        isExplaining = false
        explainError = null
        explanationText = null
        explanationMeta = null
        webView.evaluateJavascript(JS_EXTRACT_PAGE_QUESTIONS) { raw ->
            if (isDisposed.get()) return@evaluateJavascript
            val cleaned = StudyPageGuard.sanitizeQuestionText(decodeJsString(raw), maxChars = 3500)
            if (StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)) {
                currentSnippet = cleaned
                applyPageGuard(currentUrl, currentTitle, cleaned)
                return@evaluateJavascript
            }
            questionDraft = cleaned
            showStudySheet = true
            if (autoExplain) {
                if (cleaned.length >= 4) {
                    showHint("已读取当前屏题目，正在解析…")
                    requestExplain(cleaned)
                } else {
                    explainError = "未识别到当前页文字，请划选或点「粘贴题目」"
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
        openSheetOnHistory = false
        explainRequestId++
        isExplaining = false
        explainError = null
        explanationText = null
        explanationMeta = null
        if (clip.isNotBlank()) {
            val cleaned = StudyPageGuard.sanitizeQuestionText(clip, maxChars = 3500)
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
        if (!showFloatingWidget && !openSheetOnHistory) {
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
                                text = if (browseMode) {
                                    currentTitle.takeIf { it.isNotBlank() }?.take(12) ?: "超星学习通"
                                } else {
                                    "登录超星学习通"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        navigationIcon = {
                            Row {
                                TextButton(onClick = onDismiss) { Text("关闭") }
                                if (browseMode && canGoBack) {
                                    TextButton(onClick = { webViewRef?.goBack() }) { Text("返回") }
                                }
                            }
                        },
                        actions = {
                            if (browseMode) {
                                TextButton(
                                    onClick = {
                                        openSheetOnHistory = true
                                        showStudySheet = true
                                    }
                                ) { Text("历史") }
                                TextButton(onClick = onOpenStudySettings) { Text("设置") }
                            }
                            FilledTonalButton(
                                onClick = {
                                    val ok = tryCompleteLogin(currentUrl, allowOnLoginPage = true)
                                    if (!ok) {
                                        statusNotice = "尚未检测到有效登录态，请先登录后再同步"
                                    }
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text(if (browseMode) "同步" else "已登录，同步")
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
                    if (browseMode) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 8.dp, vertical = 2.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                    TextButton(
                                        onClick = {
                                            mobileFitEnabled = !mobileFitEnabled
                                            applyLayoutMode(webViewRef, mobileFitEnabled)
                                            showHint(if (mobileFitEnabled) "已开启手机重排适配" else "已切回官方原比例（可双指缩放）")
                                        }
                                    ) {
                                        Text(
                                            text = if (mobileFitEnabled) "原比例" else "手机适配",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                    TextButton(
                                        onClick = {
                                            syncStoredCookiesIntoWebView()
                                            webErrorMessage = null
                                            webViewRef?.loadUrl(XUEXITONG_OFFICIAL_HOME_URL)
                                        }
                                    ) { Text("主页", style = MaterialTheme.typography.labelMedium) }
                                    TextButton(
                                        onClick = {
                                            webErrorMessage = null
                                            webViewRef?.reload()
                                        }
                                    ) { Text("刷新", style = MaterialTheme.typography.labelMedium) }
                                }
                                Text(
                                    text = "官方学习通",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(end = 8.dp)
                                )
                            }
                        }
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "纯本地登录：仅在设备内加密保存学习通 Cookie，用于拉取未提交作业",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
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

                    webErrorMessage?.let { errMsg ->
                        Surface(
                            color = MaterialTheme.colorScheme.errorContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = errMsg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    webErrorMessage = null
                                    webViewRef?.reload()
                                }) { Text("重试") }
                            }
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
                                val instanceDisposed = AtomicBoolean(false)
                                isDisposed.set(false)
                                createSecureChaoxingWebView(
                                    context = ctx,
                                    isDisposed = instanceDisposed,
                                    onPageStarted = { view, url ->
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = true
                                        webErrorMessage = null
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        currentSnippet = ""
                                        canGoBack = view?.canGoBack() == true
                                        applyPageGuard(url ?: currentUrl, view?.title, null)
                                    },
                                    onPageFinished = { view, url ->
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = false
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = view?.canGoBack() == true
                                        if (mobileFitEnabled) {
                                            applyLayoutMode(view, fitPhone = true)
                                        }
                                        probePageGuard(view, url)
                                        if (!browseMode) {
                                            tryCompleteLogin(url, allowOnLoginPage = false)
                                        }
                                    },
                                    onTitleReceived = { view, title ->
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        currentTitle = title.orEmpty()
                                        applyPageGuard(view?.url ?: currentUrl, title, currentSnippet)
                                    },
                                    onPageError = { desc ->
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = false
                                        webErrorMessage = "页面加载异常：$desc"
                                    },
                                    onBlockedNavigation = {
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        statusNotice = "已拦截非超星页面跳转，保障账号安全"
                                    }
                                ).also { webView ->
                                    webView.tag = instanceDisposed
                                    webViewRef = webView
                                    if (clearExistingCookies) {
                                        val cm = CookieManager.getInstance()
                                        cm.removeAllCookies {
                                            cm.flush()
                                            if (!instanceDisposed.get()) {
                                                webView.loadUrl(startUrl)
                                            }
                                        }
                                    } else {
                                        if (browseMode) syncStoredCookiesIntoWebView()
                                        webView.loadUrl(startUrl)
                                    }
                                }
                            },
                            onRelease = { webView ->
                                (webView.tag as? AtomicBoolean)?.set(true)
                                if (webViewRef === webView) {
                                    webViewRef = null
                                }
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
                                onOpenExtractSheet = { extractPageAndExplain(autoExplain = true) },
                                onOpenPasteSheet = { openPasteSheet() },
                                onOpenHistorySheet = {
                                    openSheetOnHistory = true
                                    showStudySheet = true
                                },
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

    if (showStudySheet && (showFloatingWidget || openSheetOnHistory)) {
        StudyExplainSheet(
            questionText = questionDraft,
            isExplaining = isExplaining,
            explanationText = explanationText,
            explanationMeta = explanationMeta,
            errorMessage = explainError,
            historyEntries = historyEntries,
            initialTabHistory = openSheetOnHistory,
            onQuestionTextChange = {
                explainRequestId++
                isExplaining = false
                questionDraft = it
                explainError = null
            },
            onReExtract = { extractPageAndExplain(autoExplain = true) },
            onPasteFromClipboard = { clip ->
                val cleaned = StudyPageGuard.sanitizeQuestionText(clip, maxChars = 3500)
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
            onOpenHistoryEntry = { entry ->
                explainRequestId++
                isExplaining = false
                questionDraft = entry.question
                explanationText = entry.explanation
                explanationMeta = "Signal 思考模型 · 历史记录"
                explainError = null
                openSheetOnHistory = false
            },
            onDeleteHistoryEntry = { id -> app.studyHistoryStore.deleteEntry(id) },
            onClearHistory = {
                app.studyHistoryStore.clearAll()
                showHint("已清空历史记录")
            },
            onFeedback = ::showHint,
            onDismiss = {
                explainRequestId++
                isExplaining = false
                showStudySheet = false
                openSheetOnHistory = false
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
    onPageError: (String) -> Unit,
    onBlockedNavigation: () -> Unit
): WebView {
    return WebView(context).apply {
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.loadsImagesAutomatically = true
        settings.blockNetworkImage = false
        settings.cacheMode = WebSettings.LOAD_DEFAULT
        settings.useWideViewPort = true
        settings.loadWithOverviewMode = true
        settings.setSupportZoom(true)
        settings.builtInZoomControls = true
        settings.displayZoomControls = false
        settings.textZoom = 100
        settings.userAgentString = XUEXITONG_MOBILE_UA
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.javaScriptCanOpenWindowsAutomatically = false
        settings.setSupportMultipleWindows(false)
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE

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
                if (targetUrl.startsWith("http://", ignoreCase = true) &&
                    targetUrl.contains("chaoxing.com", ignoreCase = true)
                ) {
                    val upgraded = "https://" + targetUrl.substring(7)
                    if (XuexitongSyncClient.isAllowedChaoxingHttpsUrl(upgraded)) {
                        view?.loadUrl(upgraded)
                        return true
                    }
                }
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

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (isDisposed.get() || request?.isForMainFrame != true) return
                super.onReceivedError(view, request, error)
                onPageError(error?.description?.toString().orEmpty().ifBlank { "网络异常" })
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (isDisposed.get() || request?.isForMainFrame != true) return
                super.onReceivedHttpError(view, request, errorResponse)
                val code = errorResponse?.statusCode ?: 0
                if (code >= 400) {
                    onPageError("HTTP $code")
                }
            }
        }
    }
}
