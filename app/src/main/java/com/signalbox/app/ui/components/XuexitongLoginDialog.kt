package com.signalbox.app.ui.components

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.signalbox.app.data.xuexitong.XuexitongCookieStore
import com.signalbox.app.data.xuexitong.XuexitongSyncClient
import java.util.concurrent.atomic.AtomicBoolean

private const val XUEXITONG_LOGIN_URL =
    "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun XuexitongLoginDialog(
    clearExistingCookies: Boolean = false,
    onLoginSuccess: (cookieHeader: String) -> Unit,
    onDismiss: () -> Unit
) {
    val latestOnLoginSuccess by rememberUpdatedState(onLoginSuccess)
    val hasTriggeredSuccess = remember { AtomicBoolean(false) }
    val isDisposed = remember { AtomicBoolean(false) }

    var isLoading by remember { mutableStateOf(true) }
    var currentUrl by remember { mutableStateOf(XUEXITONG_LOGIN_URL) }
    var statusNotice by remember { mutableStateOf<String?>(null) }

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
        if (!allowOnLoginPage && isLoginPageUrl(extraUrl)) {
            return false
        }
        if (hasTriggeredSuccess.compareAndSet(false, true)) {
            latestOnLoginSuccess(merged)
            return true
        }
        return true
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
                                text = "登录超星学习通",
                                fontWeight = FontWeight.SemiBold
                            )
                        },
                        navigationIcon = {
                            TextButton(onClick = onDismiss) {
                                Text("关闭")
                            }
                        },
                        actions = {
                            FilledTonalButton(
                                onClick = {
                                    val ok = tryCompleteLogin(currentUrl, allowOnLoginPage = true)
                                    if (!ok) {
                                        statusNotice = "尚未检测到有效登录态，请在下方完成登录后再点击"
                                    }
                                },
                                modifier = Modifier.padding(end = 8.dp)
                            ) {
                                Text("已登录，立即同步")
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
                                text = "纯本地登录：仅在设备内加密保存学习通 Cookie，用于拉取未提交作业",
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

                    AndroidView(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        factory = { ctx ->
                            createSecureChaoxingWebView(
                                context = ctx,
                                isDisposed = isDisposed,
                                onPageStarted = { url ->
                                    if (isDisposed.get()) return@createSecureChaoxingWebView
                                    isLoading = true
                                    if (!url.isNullOrBlank()) currentUrl = url
                                },
                                onPageFinished = { url ->
                                    if (isDisposed.get()) return@createSecureChaoxingWebView
                                    isLoading = false
                                    if (!url.isNullOrBlank()) currentUrl = url
                                    tryCompleteLogin(url, allowOnLoginPage = false)
                                },
                                onBlockedNavigation = {
                                    if (isDisposed.get()) return@createSecureChaoxingWebView
                                    statusNotice = "已拦截非超星 HTTPS 页面跳转，保障账号安全"
                                }
                            ).also { webView ->
                                if (clearExistingCookies) {
                                    val cm = CookieManager.getInstance()
                                    cm.removeAllCookies {
                                        cm.flush()
                                        if (!isDisposed.get()) {
                                            webView.loadUrl(XUEXITONG_LOGIN_URL)
                                        }
                                    }
                                } else {
                                    webView.loadUrl(XUEXITONG_LOGIN_URL)
                                }
                            }
                        },
                        onRelease = { webView ->
                            isDisposed.set(true)
                            runCatching {
                                (webView.parent as? ViewGroup)?.removeView(webView)
                                webView.stopLoading()
                                webView.loadUrl("about:blank")
                                webView.webViewClient = WebViewClient()
                                webView.removeAllViews()
                                webView.destroy()
                            }
                        }
                    )
                }
            }
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun createSecureChaoxingWebView(
    context: android.content.Context,
    isDisposed: AtomicBoolean,
    onPageStarted: (String?) -> Unit,
    onPageFinished: (String?) -> Unit,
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
                onPageStarted(url)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (isDisposed.get()) return
                super.onPageFinished(view, url)
                onPageFinished(url)
            }
        }
    }
}

private val passportLoginPathRegex = Regex("""/(?:mlogin|fanyalogin|login)(?:[/.]|$)""")

private fun isLoginPageUrl(url: String?): Boolean {
    val lower = url?.trim()?.lowercase().orEmpty()
    if (lower.isBlank()) return true
    val withoutQuery = lower.substringBefore('?').substringBefore('#')
    val isPassportHost = withoutQuery.startsWith("https://passport2.chaoxing.com/") ||
        withoutQuery.startsWith("http://passport2.chaoxing.com/")
    if (isPassportHost) {
        val path = withoutQuery.substringAfter("passport2.chaoxing.com")
        if (passportLoginPathRegex.containsMatchIn(path)) {
            return true
        }
    }
    return withoutQuery.contains("/v1/login")
}
