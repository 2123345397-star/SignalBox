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
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.data.local.FloatingBallMode
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.domain.parser.XuexitongCourse
import com.signalbox.domain.service.StudyPageGuard
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.abs

private const val XUEXITONG_LOGIN_URL =
    "https://passport2.chaoxing.com/mlogin?loginType=1&newversion=true&fid=&refer=https%3A%2F%2Fi.mooc.chaoxing.com"
private const val XUEXITONG_WEB_HOME_URL = "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courses/list"
private const val XUEXITONG_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private const val JS_ENSURE_MOBILE_VIEWPORT = """
(function() {
  try {
    if (!document.querySelector('meta[name="viewport"]')) {
      var m = document.createElement('meta');
      m.name = 'viewport';
      m.content = 'width=device-width, initial-scale=1.0, maximum-scale=3.0, user-scalable=yes';
      (document.head || document.documentElement).appendChild(m);
    }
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

// Read-only extractor: prefers user selection; else gathers all visible question blocks or page text (single current page).
private const val JS_EXTRACT_PAGE_QUESTIONS = """
(function() {
  function readSelection(win) {
    try {
      var sel = win && win.getSelection ? String(win.getSelection() || '').trim() : '';
      if (sel.length >= 4) return sel;
    } catch (e) {}
    return '';
  }
  function collectQuestions(doc, out, seen) {
    if (!doc) return;
    var selectors = ['.questionLi', '.TiMu', '.mark_item', '[data-questionid]', '.singleQuesId', '.Zy_TItle'];
    for (var s = 0; s < selectors.length; s++) {
      var nodes = doc.querySelectorAll(selectors[s]);
      if (nodes.length === 0) continue;
      for (var i = 0; i < nodes.length; i++) {
        var txt = (nodes[i].innerText || '').trim();
        if (txt.length >= 6 && !seen[txt]) {
          seen[txt] = true;
          out.push(txt);
        }
        if (out.length >= 15) return;
      }
      if (out.length > 0) return;
    }
  }
  var sel = readSelection(window);
  if (!sel) {
    var frames0 = document.querySelectorAll('iframe');
    for (var f = 0; f < frames0.length; f++) {
      try {
        var fw = frames0[f].contentWindow;
        sel = readSelection(fw);
        if (sel) break;
      } catch (e) {}
    }
  }
  if (sel) return sel.slice(0, 6000);

  var blocks = [];
  var seen = {};
  collectQuestions(document, blocks, seen);
  var frames = document.querySelectorAll('iframe');
  for (var i = 0; i < frames.length; i++) {
    try {
      collectQuestions(frames[i].contentDocument, blocks, seen);
    } catch (e) {}
  }
  if (blocks.length > 0) {
    return blocks.join('\n\n---\n\n').slice(0, 6000);
  }
  var allText = [];
  try {
    if (document.body && document.body.innerText) {
      allText.push(document.body.innerText.trim());
    }
  } catch (e) {}
  for (var j = 0; j < frames.length; j++) {
    try {
      var fd = frames[j].contentDocument;
      if (fd && fd.body && fd.body.innerText) {
        allText.push(fd.body.innerText.trim());
      }
    } catch (e) {}
  }
  return allText.join('\n\n').slice(0, 6000);
})();
"""

private val courseBadgePalette = listOf(
    Color(0xFF3154D1),
    Color(0xFF0E7C7B),
    Color(0xFF7C3AED),
    Color(0xFFD97706),
    Color(0xFFBE185D),
    Color(0xFF0369A1)
)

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

    var showNativeCoursesHome by remember(browseMode) { mutableStateOf(browseMode) }
    var coursesList by remember { mutableStateOf<List<XuexitongCourse>>(emptyList()) }
    var isLoadingCourses by remember { mutableStateOf(false) }
    var coursesError by remember { mutableStateOf<String?>(null) }
    var courseSearchQuery by remember { mutableStateOf("") }

    var pendingWebUrl by remember(browseMode) {
        mutableStateOf(if (browseMode) XUEXITONG_WEB_HOME_URL else XUEXITONG_LOGIN_URL)
    }
    var isLoading by remember { mutableStateOf(true) }
    var currentUrl by remember(browseMode) {
        mutableStateOf(if (browseMode) XUEXITONG_WEB_HOME_URL else XUEXITONG_LOGIN_URL)
    }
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

    fun loadNativeCourses() {
        val cookie = app.xuexitongCookieStore.getCookie().orEmpty()
        if (!XuexitongCookieStore.hasAuthCookies(cookie)) {
            coursesError = "未检测到登录态，请先点击下方「打开网页版登录」"
            return
        }
        isLoadingCourses = true
        coursesError = null
        scope.launch {
            val result = app.xuexitongSyncClient.loadCourses(cookie)
            isLoadingCourses = false
            result.onSuccess { list ->
                coursesList = list
                if (list.isEmpty()) {
                    coursesError = "暂未拉取到课程，可点击下方「打开网页版」浏览"
                }
            }.onFailure { err ->
                coursesError = err.localizedMessage ?: "加载课程失败，请重试"
            }
        }
    }

    LaunchedEffect(browseMode) {
        if (browseMode) {
            loadNativeCourses()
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
        val cleaned = StudyPageGuard.sanitizeQuestionText(rawQuestion)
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
                explainError = err.localizedMessage ?: "网络较慢，请稍后重试"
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
                    showHint("已识别当前页内容，正在解析…")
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

    fun openUrlInWebView(url: String) {
        statusNotice = null
        pendingWebUrl = url
        currentUrl = url
        showNativeCoursesHome = false
        webViewRef?.loadUrl(url)
    }

    val showFloatingWidget = browseMode &&
        !showNativeCoursesHome &&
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
                                text = when {
                                    showNativeCoursesHome -> "我的课程"
                                    browseMode -> currentTitle.takeIf { it.isNotBlank() }?.take(12) ?: "学习通作业"
                                    else -> "登录超星学习通"
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        navigationIcon = {
                            Row {
                                TextButton(onClick = onDismiss) {
                                    Text("关闭")
                                }
                                if (browseMode && !showNativeCoursesHome) {
                                    TextButton(
                                        onClick = {
                                            if (canGoBack) {
                                                webViewRef?.goBack()
                                            } else {
                                                showNativeCoursesHome = true
                                                statusNotice = null
                                            }
                                        }
                                    ) {
                                        Text(if (canGoBack) "返回" else "课程")
                                    }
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
                                TextButton(onClick = onOpenStudySettings) {
                                    Text("设置")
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
                    if (showNativeCoursesHome) {
                        NativeMobileCourseList(
                            courses = coursesList,
                            isLoading = isLoadingCourses,
                            errorMessage = coursesError,
                            searchQuery = courseSearchQuery,
                            onSearchQueryChange = { courseSearchQuery = it },
                            onRetry = ::loadNativeCourses,
                            onOpenCourse = { course ->
                                openUrlInWebView(app.xuexitongSyncClient.buildCourseWorkListUrl(course))
                            },
                            onOpenWebPortal = { openUrlInWebView(XUEXITONG_WEB_HOME_URL) }
                        )
                    } else {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 7.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = if (browseMode) {
                                        "点小信箱识别当前页 · 长按打开历史与设置 · 考试页自动隐藏"
                                    } else {
                                        "纯本地登录：仅在设备内加密保存学习通 Cookie"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f)
                                )
                                if (browseMode) {
                                    TextButton(onClick = { showNativeCoursesHome = true }) {
                                        Text("切回课程", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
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
                                    val instanceDisposed = AtomicBoolean(false)
                                    isDisposed.set(false)
                                    createSecureChaoxingWebView(
                                        context = ctx,
                                        isDisposed = instanceDisposed,
                                        onPageStarted = { view, url ->
                                            if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                            isLoading = true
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
                                            view?.evaluateJavascript(JS_ENSURE_MOBILE_VIEWPORT, null)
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
                                        onBlockedNavigation = {
                                            if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                            statusNotice = "已拦截非超星 HTTPS 页面跳转，保障账号安全"
                                        }
                                    ).also { webView ->
                                        webView.tag = instanceDisposed
                                        webViewRef = webView
                                        if (clearExistingCookies) {
                                            val cm = CookieManager.getInstance()
                                            cm.removeAllCookies {
                                                cm.flush()
                                                if (!instanceDisposed.get()) {
                                                    webView.loadUrl(pendingWebUrl)
                                                }
                                            }
                                        } else {
                                            webView.loadUrl(pendingWebUrl)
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

@Composable
private fun NativeMobileCourseList(
    courses: List<XuexitongCourse>,
    isLoading: Boolean,
    errorMessage: String?,
    searchQuery: String,
    onSearchQueryChange: (String) -> Unit,
    onRetry: () -> Unit,
    onOpenCourse: (XuexitongCourse) -> Unit,
    onOpenWebPortal: () -> Unit
) {
    val isDark = isSystemInDarkTheme()
    val pageBg = if (isDark) Color(0xFF0F131A) else Color(0xFFF2F4F8)
    val cardBg = if (isDark) Color(0xFF1A202B) else Color.White

    val filtered = remember(courses, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) courses else courses.filter { it.courseName.lowercase().contains(q) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(pageBg)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                singleLine = true,
                placeholder = { Text("搜索课程名称…") }
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "手机端原生课程列表（${filtered.size} 门）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = onOpenWebPortal) {
                    Text("打开原网页版")
                }
            }
        }

        if (isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                repeat(3) { idx ->
                    StaggeredSpringItem(index = idx) {
                        SignalSkeletonCard()
                    }
                }
            }
        } else if (!errorMessage.isNullOrBlank() && courses.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = errorMessage,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onRetry, shape = RoundedCornerShape(12.dp)) {
                        Text("重试")
                    }
                    FilledTonalButton(onClick = onOpenWebPortal, shape = RoundedCornerShape(12.dp)) {
                        Text("打开网页版")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                itemsIndexed(filtered, key = { _, c -> "${c.courseId}_${c.clazzId}" }) { idx, course ->
                    val badgeColor = courseBadgePalette[abs(course.courseName.hashCode()) % courseBadgePalette.size]
                    val initial = course.courseName.trim().firstOrNull()?.toString() ?: "课"
                    StaggeredSpringItem(index = idx) {
                        Surface(
                            onClick = { onOpenCourse(course) },
                            shape = RoundedCornerShape(18.dp),
                            color = cardBg,
                            shadowElevation = 2.dp,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(badgeColor),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = initial,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = Color.White
                                    )
                                }
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = course.courseName,
                                        style = MaterialTheme.typography.bodyLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "点击查看课程作业与练习",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "›",
                                    style = MaterialTheme.typography.headlineSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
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
        // 允许 HTTPS 页面加载超星历史 HTTP CDN 图片资源，顶层导航仍严格限定 HTTPS chaoxing.com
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
