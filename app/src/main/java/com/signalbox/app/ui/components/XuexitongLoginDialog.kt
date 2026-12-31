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
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.signalbox.app.SignalBoxApp
import com.signalbox.app.data.local.StudyAssistantSettings
import com.signalbox.app.data.study.StudyAssistantClient
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import com.signalbox.domain.service.StudyPageGuard
import com.signalbox.domain.service.StudySolutionParser
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import org.json.JSONTokener
import java.util.concurrent.atomic.AtomicBoolean

private const val XUEXITONG_LOGIN_URL =
    "https://passport2.chaoxing.com/mlogin?loginType=1&newversion=true&fid=&refer=https%3A%2F%2Fi.chaoxing.com%2Fbase"
private const val XUEXITONG_OFFICIAL_HOME_URL = "https://i.chaoxing.com/base"
private const val XUEXITONG_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

private const val FAST_MAX_BATCH_CHARS = 6_500
private const val FAST_MAX_QUESTIONS_PER_BATCH = 13
private const val DETAIL_MAX_BATCH_CHARS = 3_000
private const val DETAIL_MAX_QUESTIONS_PER_BATCH = 5
private const val MAX_CONCURRENT_BATCHES = 4

private const val JS_PAGE_GUARD_PROBE = """
(function() {
  var title = document.title || '';
  var snippet = '';
  try {
    snippet = (document.body && document.body.innerText) ? document.body.innerText.slice(0, 450) : '';
  } catch (e) {}
  var selectors = ['.questionLi', '.TiMu', '.mark_item', '[data-questionid]', '.singleQuesId', '.Zy_TItle'];
  function countDocQuestions(doc) {
    if (!doc) return 0;
    for (var s = 0; s < selectors.length; s++) {
      var sel = selectors[s];
      var nodes = doc.querySelectorAll(sel);
      if (nodes.length === 0) continue;
      var cnt = 0;
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i].querySelector && nodes[i].querySelector(sel)) continue;
        var t = (nodes[i].innerText || '').trim();
        if (t.length >= 6) cnt++;
      }
      if (cnt > 0) return cnt;
    }
    return 0;
  }
  var questionCount = countDocQuestions(document);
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
        questionCount += countDocQuestions(doc);
      } catch (e2) {}
    }
  } catch (e3) {}
  return JSON.stringify({ title: title, snippet: snippet.slice(0, 950), questionCount: questionCount });
})();
"""

// Single-page read-only extractor (no scrolling required, zero cross-page requests, no question/char cap on capture):
// selection > all question blocks on current page & same-origin iframes > full page text.
private const val JS_EXTRACT_PAGE_QUESTIONS = """
(function() {
  function readSelection(win) {
    try {
      var sel = win && win.getSelection ? String(win.getSelection() || '').trim() : '';
      if (sel.length >= 4) return sel;
    } catch (e) {}
    return '';
  }
  function collectAllQuestions(doc, out, seen) {
    if (!doc) return;
    var selectors = ['.questionLi', '.TiMu', '.mark_item', '[data-questionid]', '.singleQuesId', '.Zy_TItle'];
    for (var s = 0; s < selectors.length; s++) {
      var sel = selectors[s];
      var nodes = doc.querySelectorAll(sel);
      if (nodes.length === 0) continue;
      var matched = 0;
      for (var i = 0; i < nodes.length; i++) {
        if (nodes[i].querySelector && nodes[i].querySelector(sel)) continue;
        var txt = (nodes[i].innerText || '').trim();
        if (txt.length >= 6 && !seen[txt]) {
          seen[txt] = true;
          out.push(txt);
          matched++;
        }
      }
      if (matched > 0) return;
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
  if (sel) {
    return JSON.stringify({ mode: 'selection', blocks: [sel] });
  }

  var blocks = [];
  var seen = {};
  collectAllQuestions(document, blocks, seen);
  var frames = document.querySelectorAll('iframe');
  for (var j = 0; j < frames.length; j++) {
    try {
      collectAllQuestions(frames[j].contentDocument, blocks, seen);
    } catch (e) {}
  }
  if (blocks.length > 0) {
    return JSON.stringify({ mode: 'questions', blocks: blocks });
  }
  var raw = '';
  try {
    if (document.body && document.body.innerText) raw = document.body.innerText.trim();
  } catch (e) {}
  if (raw.length < 40) {
    for (var k = 0; k < frames.length; k++) {
      try {
        var fd = frames[k].contentDocument;
        if (fd && fd.body && fd.body.innerText) {
          var ft = fd.body.innerText.trim();
          if (ft.length > 0) raw += (raw ? '\n\n' : '') + ft;
        }
      } catch (e2) {}
    }
  }
  return JSON.stringify({ mode: 'raw', blocks: raw ? [raw] : [] });
})();
"""

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XuexitongLoginDialog(
    clearExistingCookies: Boolean = false,
    browseMode: Boolean = false,
    initialBrowseUrl: String? = null,
    studyAssistantSettings: StudyAssistantSettings = StudyAssistantSettings(),
    studyAssistantClient: StudyAssistantClient? = null,
    onOpenStudySettings: () -> Unit = {},
    onLoginSuccess: (cookieHeader: String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val app = context.applicationContext as SignalBoxApp
    val historyEntries by app.studyHistoryStore.historyState.collectAsStateWithLifecycle()
    val latestOnLoginSuccess by rememberUpdatedState(onLoginSuccess)
    val hasTriggeredSuccess = remember { AtomicBoolean(false) }
    val isDisposed = remember { AtomicBoolean(false) }
    val scope = rememberCoroutineScope()

    val safeBrowseStartUrl = initialBrowseUrl
        ?.takeIf { XuexitongSyncClient.isAllowedChaoxingHttpsUrl(it) }
        ?: XUEXITONG_OFFICIAL_HOME_URL
    val startUrl = if (browseMode) safeBrowseStartUrl else XUEXITONG_LOGIN_URL
    var isLoading by remember { mutableStateOf(true) }
    var webErrorMessage by remember { mutableStateOf<String?>(null) }
    var currentUrl by remember(browseMode, startUrl) { mutableStateOf(startUrl) }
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
    var showAnswerStrip by remember { mutableStateOf(false) }
    var answerStripPage by remember { mutableIntStateOf(0) }
    var openSheetOnHistory by remember { mutableStateOf(false) }
    var questionDraft by remember { mutableStateOf("") }
    var extractedBlocks by remember { mutableStateOf<List<String>>(emptyList()) }
    var detectedQuestionCount by remember { mutableIntStateOf(0) }
    var lastHintedQuestionUrl by remember { mutableStateOf("") }
    var explanationText by remember { mutableStateOf<String?>(null) }
    var explanationMeta by remember { mutableStateOf<String?>(null) }
    var explainError by remember { mutableStateOf<String?>(null) }
    var isExplaining by remember { mutableStateOf(false) }
    var fastAnswerMode by remember(studyAssistantSettings.defaultFastMode) {
        mutableStateOf(studyAssistantSettings.defaultFastMode)
    }
    var explainingProgress by remember { mutableStateOf<String?>(null) }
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

    fun applyPageGuard(url: String?, title: String?, snippet: String?) {
        val examDetected = StudyPageGuard.isExamPage(url = url, title = title, bodySnippet = snippet)
        isExamPageBlocked = examDetected
        if (examDetected) {
            explainRequestId++
            isExplaining = false
            explainingProgress = null
            detectedQuestionCount = 0
            showAnswerStrip = false
            showStudySheet = false
            if (browseMode) {
                statusNotice = "当前为考试页，小信箱悬浮球已自动隐藏"
            }
        }
    }

    fun probePageGuard(webView: WebView?, url: String?) {
        if (isDisposed.get() || webView == null) return
        val effectiveUrl = url ?: currentUrl
        if (StudyPageGuard.isExamPage(effectiveUrl, webView.title, null)) {
            currentSnippet = ""
            detectedQuestionCount = 0
            applyPageGuard(effectiveUrl, webView.title, null)
            return
        }
        webView.evaluateJavascript(JS_PAGE_GUARD_PROBE) { raw ->
            if (isDisposed.get() || webViewRef !== webView) return@evaluateJavascript
            val obj = runCatching { JSONObject(decodeJsString(raw)) }.getOrNull()
            val probedTitle = obj?.optString("title").orEmpty().ifBlank { webView.title.orEmpty() }
            val probedSnippet = obj?.optString("snippet").orEmpty()
            val qCount = obj?.optInt("questionCount", 0) ?: 0
            currentTitle = probedTitle
            currentSnippet = probedSnippet
            applyPageGuard(effectiveUrl, probedTitle, probedSnippet)
            val allowedNow = browseMode &&
                !isExamPageBlocked &&
                StudyPageGuard.isStudyAssistantAllowed(effectiveUrl, probedTitle, probedSnippet)
            detectedQuestionCount = if (allowedNow) qCount else 0
            if (allowedNow && qCount > 0 && lastHintedQuestionUrl != effectiveUrl) {
                lastHintedQuestionUrl = effectiveUrl
                showHint("检测到当前页约 $qCount 题，点小信箱一键解析")
            }
        }
    }

    fun requestExplain(rawQuestion: String, blocksOverride: List<String>? = null) {
        val client = studyAssistantClient
        if (client == null) {
            onOpenStudySettings()
            return
        }
        val cleanedFull = StudyPageGuard.sanitizeQuestionText(rawQuestion, maxChars = Int.MAX_VALUE)
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet) ||
            StudyPageGuard.isExamPage(currentUrl, currentTitle, cleanedFull)
        ) {
            applyPageGuard(currentUrl, currentTitle, cleanedFull)
            return
        }
        if (cleanedFull.length < 4) {
            explainError = "未读取到完整题目，请划选或点「粘贴题目」"
            return
        }
        val useFastMode = fastAnswerMode
        val maxBatchChars = if (useFastMode) FAST_MAX_BATCH_CHARS else DETAIL_MAX_BATCH_CHARS
        val maxPerBatch = if (useFastMode) FAST_MAX_QUESTIONS_PER_BATCH else DETAIL_MAX_QUESTIONS_PER_BATCH

        val sourceBlocks = when {
            !blocksOverride.isNullOrEmpty() -> blocksOverride
            extractedBlocks.isNotEmpty() -> extractedBlocks
            else -> StudySolutionParser.splitRawTextIntoQuestionBlocks(cleanedFull)
        }.map { StudyPageGuard.sanitizeQuestionText(it, maxChars = maxBatchChars) }
            .filter { it.length >= 4 }

        val batches = StudySolutionParser.splitQuestionBatches(
            blocks = sourceBlocks,
            maxQuestionsPerBatch = maxPerBatch,
            maxBatchChars = maxBatchChars
        )
        if (batches.isEmpty()) {
            explainError = "未读取到有效题目，请划选或点「粘贴题目」"
            return
        }

        val reqId = ++explainRequestId
        isExplaining = true
        answerStripPage = 0
        explainingProgress = if (batches.size > 1) {
            "并发加速 0/${batches.size}批 (${sourceBlocks.size}题)"
        } else {
            if (useFastMode) "极速识题中…" else "正在分析…"
        }
        explainError = null
        explanationText = null
        explanationMeta = null
        val savedTitle = currentTitle.ifBlank { "学习通练习" }
        scope.launch {
            val orderedParts = arrayOfNulls<String>(batches.size)
            var completedCount = 0
            var resolvedModel = "Signal 思考模型"
            var failedMessage: String? = null
            var examBlockedInRun = false
            val semaphore = Semaphore(MAX_CONCURRENT_BATCHES)

            supervisorScope {
                val jobs = mutableListOf<kotlinx.coroutines.Job>()
                val deferreds = batches.mapIndexed { index, batch ->
                    async {
                        semaphore.withPermit {
                            if (isDisposed.get() || reqId != explainRequestId || examBlockedInRun) return@withPermit
                            val batchText = batch.joinToString(StudySolutionParser.BATCH_SEPARATOR)
                            val result = client.explainQuestion(
                                questionText = batchText,
                                fastMode = useFastMode
                            )
                            if (isDisposed.get() || reqId != explainRequestId || examBlockedInRun) return@withPermit
                            val failure = result.exceptionOrNull()
                            if (failure != null) {
                                val msg = failure.localizedMessage ?: "分析超时，请先划选单题再试"
                                if (failedMessage == null) failedMessage = msg
                                if (msg.contains("考试")) {
                                    examBlockedInRun = true
                                    jobs.forEach { it.cancel() }
                                    applyPageGuard(currentUrl, currentTitle, batchText)
                                }
                                return@withPermit
                            }
                            val res = result.getOrThrow()
                            resolvedModel = res.model.ifBlank { "Signal 思考模型" }
                            orderedParts[index] = res.explanation.trim()
                            completedCount++
                            explanationText = orderedParts.filterNotNull().joinToString("\n")
                            explanationMeta = if (batches.size > 1) {
                                "$resolvedModel · 已完成 $completedCount/${batches.size} 批"
                            } else {
                                resolvedModel
                            }
                            if (batches.size > 1) {
                                explainingProgress = "已完成 $completedCount/${batches.size} 批（共 ${sourceBlocks.size} 题）…"
                            }
                        }
                    }.also { jobs.add(it) }
                }
                deferreds.awaitAll()
            }

            if (isDisposed.get() || reqId != explainRequestId) return@launch
            isExplaining = false
            explainingProgress = null
            val nonNullParts = orderedParts.filterNotNull()
            if (nonNullParts.isNotEmpty()) {
                val combined = nonNullParts.joinToString("\n")
                app.studyHistoryStore.addEntry(
                    question = cleanedFull,
                    explanation = combined,
                    pageTitle = savedTitle
                )
            }
            if (failedMessage != null) {
                explainError = if (nonNullParts.isNotEmpty()) {
                    "已完成 ${nonNullParts.size}/${batches.size} 批，部分中断：$failedMessage"
                } else {
                    failedMessage
                }
            } else {
                showHint(
                    if (batches.size > 1) "已极速返回 ${sourceBlocks.size} 题并存入历史"
                    else "AI 分析完成，已存历史"
                )
            }
        }
    }

    fun extractPageAndExplain(autoExplain: Boolean = true, morphToStrip: Boolean = false) {
        val webView = webViewRef ?: return
        if (isDisposed.get()) return
        if (!StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)) {
            applyPageGuard(currentUrl, currentTitle, currentSnippet)
            return
        }
        openSheetOnHistory = false
        explainRequestId++
        isExplaining = false
        explainingProgress = null
        explainError = null
        explanationText = null
        explanationMeta = null
        answerStripPage = 0
        if (morphToStrip && autoExplain) {
            showStudySheet = false
            showAnswerStrip = true
            explainingProgress = "正在抓取当前页题目…"
        }
        webView.evaluateJavascript(JS_EXTRACT_PAGE_QUESTIONS) { raw ->
            if (isDisposed.get()) return@evaluateJavascript
            val parsedObj = runCatching { JSONObject(decodeJsString(raw)) }.getOrNull()
            val mode = parsedObj?.optString("mode").orEmpty()
            val rawBlocks = buildList {
                val arr = parsedObj?.optJSONArray("blocks")
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val item = StudyPageGuard.sanitizeQuestionText(arr.optString(i), maxChars = Int.MAX_VALUE)
                        if (item.length >= 4) add(item)
                    }
                }
            }
            val cleanedBlocks = when {
                rawBlocks.size > 1 -> rawBlocks
                rawBlocks.size == 1 && mode == "questions" -> rawBlocks
                rawBlocks.size == 1 -> StudySolutionParser.splitRawTextIntoQuestionBlocks(rawBlocks[0])
                else -> emptyList()
            }
            val joined = StudyPageGuard.sanitizeQuestionText(
                cleanedBlocks.joinToString(StudySolutionParser.BATCH_SEPARATOR),
                maxChars = Int.MAX_VALUE
            )
            if (StudyPageGuard.isExamPage(currentUrl, currentTitle, joined)) {
                currentSnippet = joined
                applyPageGuard(currentUrl, currentTitle, joined)
                return@evaluateJavascript
            }
            extractedBlocks = cleanedBlocks
            if (mode == "questions" && cleanedBlocks.isNotEmpty()) {
                detectedQuestionCount = cleanedBlocks.size
            }
            questionDraft = joined
            if (!(morphToStrip && autoExplain)) {
                showStudySheet = true
            }
            if (autoExplain) {
                if (joined.length >= 4) {
                    requestExplain(joined, blocksOverride = cleanedBlocks)
                } else {
                    explainingProgress = null
                    explainError = "未识别到题目文字"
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
        explainingProgress = null
        extractedBlocks = emptyList()
        explainError = null
        explanationText = null
        explanationMeta = null
        if (clip.isNotBlank()) {
            val cleaned = StudyPageGuard.sanitizeQuestionText(clip, maxChars = Int.MAX_VALUE)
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
        val urls = buildList {
            addAll(XuexitongCookieStore.CHAOXING_COOKIE_URLS)
            if (!extraUrl.isNullOrBlank()) add(extraUrl)
        }
        val rawList = urls.map { url -> runCatching { cookieManager.getCookie(url) }.getOrNull() }
        return XuexitongCookieStore.mergeCookieStrings(*rawList.toTypedArray())
    }

    DisposableEffect(lifecycleOwner, webViewRef) {
        val activeWebView = webViewRef
        val observer = LifecycleEventObserver { _, event ->
            val target = activeWebView ?: return@LifecycleEventObserver
            when (event) {
                Lifecycle.Event.ON_PAUSE -> runCatching {
                    target.onPause()
                    target.pauseTimers()
                }
                Lifecycle.Event.ON_RESUME -> runCatching {
                    target.onResume()
                    target.resumeTimers()
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            runCatching { activeWebView?.resumeTimers() }
        }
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
        !isExamPageBlocked &&
        StudyPageGuard.isStudyAssistantAllowed(currentUrl, currentTitle, currentSnippet)

    LaunchedEffect(showFloatingWidget) {
        if (!showFloatingWidget && !openSheetOnHistory) {
            showAnswerStrip = false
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
                            TextButton(onClick = onDismiss) { Text("关闭") }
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(
                                    enabled = canGoBack,
                                    onClick = {
                                        webErrorMessage = null
                                        webViewRef?.goBack()
                                    }
                                ) { Text("返回", style = MaterialTheme.typography.labelMedium) }
                                TextButton(
                                    onClick = {
                                        webErrorMessage = null
                                        webViewRef?.reload()
                                    }
                                ) { Text("刷新", style = MaterialTheme.typography.labelMedium) }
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
                                        detectedQuestionCount = 0
                                        canGoBack = view?.canGoBack() == true
                                        applyPageGuard(url ?: currentUrl, view?.title, null)
                                    },
                                    onPageFinished = { view, url ->
                                        if (instanceDisposed.get()) return@createSecureChaoxingWebView
                                        isLoading = false
                                        if (!url.isNullOrBlank()) currentUrl = url
                                        canGoBack = view?.canGoBack() == true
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
                                    webView.resumeTimers()
                                    webView.onPause()
                                    webView.removeAllViews()
                                    webView.destroy()
                                }
                            }
                        )

                        if (showFloatingWidget) {
                            if (showAnswerStrip) {
                                val compactAnswers = remember(explanationText) {
                                    explanationText?.let { StudySolutionParser.parseCompactAnswers(it) }.orEmpty()
                                }
                                StudyAnswerStripBar(
                                    answers = compactAnswers,
                                    fallbackText = explanationText,
                                    isExplaining = isExplaining || explainingProgress != null,
                                    progressLabel = explainingProgress,
                                    errorMessage = explainError,
                                    maxWidthPx = maxWidthPx,
                                    maxHeightPx = maxHeightPx,
                                    page = answerStripPage,
                                    onPageChange = { answerStripPage = it },
                                    onOpenDetail = {
                                        openSheetOnHistory = false
                                        showStudySheet = true
                                    },
                                    onRetry = { extractPageAndExplain(autoExplain = true, morphToStrip = true) },
                                    onCollapse = {
                                        showAnswerStrip = false
                                    }
                                )
                            } else {
                                StudyMailboxFloatingWidget(
                                    settings = studyAssistantSettings,
                                    mode = floatingMode,
                                    maxWidthPx = maxWidthPx,
                                    maxHeightPx = maxHeightPx,
                                    onModeChange = { floatingMode = it },
                                    onOpenExtractSheet = {
                                        extractPageAndExplain(autoExplain = true, morphToStrip = fastAnswerMode)
                                    },
                                    onOpenPasteSheet = { openPasteSheet() },
                                    onOpenHistorySheet = {
                                        openSheetOnHistory = true
                                        showStudySheet = true
                                    },
                                    onOpenSettings = onOpenStudySettings,
                                    onFeedback = ::showHint
                                )
                            }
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
            explainingProgress = explainingProgress,
            detectedQuestionCount = extractedBlocks.size.takeIf { it > 0 } ?: detectedQuestionCount,
            fastAnswerMode = fastAnswerMode,
            onFastAnswerModeChange = { fastAnswerMode = it },
            explanationText = explanationText,
            explanationMeta = explanationMeta,
            errorMessage = explainError,
            historyEntries = historyEntries,
            initialTabHistory = openSheetOnHistory,
            onQuestionTextChange = {
                explainRequestId++
                isExplaining = false
                explainingProgress = null
                extractedBlocks = emptyList()
                questionDraft = it
                explainError = null
            },
            onReExtract = { extractPageAndExplain(autoExplain = true) },
            onPasteFromClipboard = { clip ->
                val cleaned = StudyPageGuard.sanitizeQuestionText(clip, maxChars = Int.MAX_VALUE)
                if (StudyPageGuard.isExamPage(currentUrl, currentTitle, cleaned)) {
                    explainError = "检测到考试内容，已拒绝解析"
                    return@StudyExplainSheet
                }
                explainRequestId++
                isExplaining = false
                explainingProgress = null
                extractedBlocks = emptyList()
                questionDraft = cleaned
                explainError = null
                explanationText = null
                showHint("剪贴板已填入，点击生成解析")
            },
            onExplain = { requestExplain(questionDraft) },
            onOpenHistoryEntry = { entry ->
                explainRequestId++
                isExplaining = false
                explainingProgress = null
                extractedBlocks = emptyList()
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
                explainingProgress = null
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
        settings.mediaPlaybackRequiresUserGesture = true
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
