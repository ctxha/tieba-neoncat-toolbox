package com.tiebatoolbox.android.xgif.ui

import android.annotation.SuppressLint
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.xgif.core.XCookieParser
import com.tiebatoolbox.android.xgif.core.XWebProof
import kotlinx.coroutines.delay

private const val X_LOGIN_URL = "https://x.com/i/flow/login"

// Inspect only the first-party navigation controls. Never pass credentials through JavaScript.
private const val X_NAV_STATE = """
(() => {
  if (location.origin !== 'https://x.com' || window !== window.top) return null;
  const visible = s => Array.from(document.querySelectorAll(s)).find(n => n.getClientRects().length > 0);
  const profile = visible('a[data-testid="AppTabBar_Profile_Link"]');
  return {
    page: location.href,
    login: !!visible('[data-testid="loginButton"],input[autocomplete="current-password"],input[autocomplete="username"]'),
    profile: profile ? profile.getAttribute('href') || '' : '',
    menu: !!visible('[data-testid="SideNav_AccountSwitcher_Button"],[data-testid="DashDrawer-DrawerHeader"]'),
    privateNav: !!visible('a[href="/notifications"]') &&
      !!visible('a[href="/home"],a[href="/messages"],a[href="/i/chat"]')
  };
})()
"""

// Android shares the WebView cookie jar across all tools. Clear only X session cookies.
private fun clearXSession() {
    val cm = CookieManager.getInstance()
    for (name in listOf("auth_token", "ct0", "twid")) {
        val expired = "$name=; Max-Age=0; Path=/; Secure; HttpOnly"
        cm.setCookie("https://x.com/", expired)
        cm.setCookie("https://x.com/", "$expired; Domain=x.com")
    }
    cm.flush()
}
private val XBrandBlue = Color(0xFF1D9BF0)

/**
 * Fullscreen overlay rendered directly inside MainActivity's root container (NOT inside a Compose Dialog),
 * with full child-window popup support (onCreateWindow / onCloseWindow) so X's "Sign in with Google"
 * and Apple OAuth flows preserve window.opener and return tokens cleanly to x.com.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun XWebLoginOverlay(
    onCredentialsCaptured: (authToken: String, ct0: String, proof: XWebProof?) -> Unit,
    onSwitchToManual: () -> Unit,
    onDismiss: () -> Unit
) {
    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var currentHost by remember { mutableStateOf("x.com") }
    var hint by remember { mutableStateOf("请登录并进入 X 首页，看到账号菜单后将自动返回") }
    var containerRef by remember { mutableStateOf<FrameLayout?>(null) }
    var primaryWebViewRef by remember { mutableStateOf<WebView?>(null) }
    var popupWebViewRef by remember { mutableStateOf<WebView?>(null) }

    fun closePopup() {
        val popup = popupWebViewRef ?: return
        popupWebViewRef = null
        containerRef?.removeView(popup)
        runCatching {
            popup.stopLoading()
            popup.destroy()
        }
        val main = primaryWebViewRef
        canGoBack = main?.canGoBack() == true
        runCatching {
            val h = android.net.Uri.parse(main?.url.orEmpty()).host
            if (!h.isNullOrBlank()) currentHost = h
        }
    }

    BackHandler {
        val popup = popupWebViewRef
        val main = primaryWebViewRef
        when {
            popup != null && popup.canGoBack() -> popup.goBack()
            popup != null -> closePopup()
            main != null && main.canGoBack() -> main.goBack()
            else -> onDismiss()
        }
    }

    var checking by remember { mutableStateOf(false) }

    fun tryExtractCookies(manualClick: Boolean = false) {
        val view = primaryWebViewRef ?: return
        if (captured || checking || popupWebViewRef != null) return
        val page = view.url
        if (!XWebProof.isAccountPage(page)) {
            if (manualClick) hint = "请先在 X 网页内完成验证，进入首页后再试。"
            return
        }
        checking = true
        view.evaluateJavascript(X_NAV_STATE) { result ->
            checking = false
            if (captured || primaryWebViewRef !== view || popupWebViewRef != null ||
                view.url != page) return@evaluateJavascript
            val proof = XWebProof.fromPage(page, result)
            if (proof == null && !manualClick) {
                hint = "等待 X 首页显示账号菜单。若已看到首页，可点下方按钮手动校验。"
                return@evaluateJavascript
            }
            val raw = CookieManager.getInstance().getCookie("https://x.com/").orEmpty()
            val parsed = runCatching { XCookieParser.parseCredentials(raw) }.getOrNull()
            if (parsed == null || parsed.second.isBlank()) {
                hint = "网页尚未建立完整的 X 会话，请完成登录后稍等。"
                return@evaluateJavascript
            }
            captured = true
            onCredentialsCaptured(parsed.first, parsed.second, proof)
        }
    }

    // Poll cookies gently so X's React SPA redirect to /home is detected immediately
    LaunchedEffect(Unit) {
        while (!captured) {
            delay(1500L)
            tryExtractCookies(manualClick = false)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            captured = true
            closePopup()
            primaryWebViewRef?.stopLoading()
            primaryWebViewRef?.destroy()
            primaryWebViewRef = null
            containerRef = null
            clearXSession()
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = NeonColors.SurfaceSolid
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss, modifier = Modifier.size(40.dp)) {
                    Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = NeonColors.Ink)
                }
                if (canGoBack || popupWebViewRef != null) {
                    IconButton(
                        onClick = {
                            val popup = popupWebViewRef
                            when {
                                popup != null && popup.canGoBack() -> popup.goBack()
                                popup != null -> closePopup()
                                else -> primaryWebViewRef?.goBack()
                            }
                        },
                        modifier = Modifier.size(38.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "返回上一页",
                            tint = NeonColors.InkSoft
                        )
                    }
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (popupWebViewRef != null) "第三方授权登录（X）" else "网页登录 X (Twitter)",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "$currentHost · Keystore 加密存储",
                        fontSize = 11.sp,
                        color = NeonColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = { (popupWebViewRef ?: primaryWebViewRef)?.reload() },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = NeonColors.InkSoft)
                }
            }

            if (progress in 1..99) {
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(2.5.dp),
                    color = XBrandBlue,
                    trackColor = NeonColors.SegmentTrack
                )
            } else {
                HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
            }

            // FrameLayout container supporting primary x.com WebView + OAuth popup child WebView
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Color.Black)
            ) {
                AndroidView(
                    modifier = Modifier.fillMaxSize(),
                    factory = { ctx ->
                        val container = FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                        containerRef = container

                        fun configureCommonSettings(wv: WebView) {
                            wv.layoutParams = FrameLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                            wv.isFocusable = true
                            wv.isFocusableInTouchMode = true
                            wv.settings.javaScriptEnabled = true
                            wv.settings.domStorageEnabled = true
                            wv.settings.useWideViewPort = true
                            wv.settings.loadWithOverviewMode = true
                            wv.settings.allowFileAccess = false
                            wv.settings.allowContentAccess = false
                            wv.settings.javaScriptCanOpenWindowsAutomatically = false
                            wv.settings.setSupportMultipleWindows(true)
                            wv.settings.cacheMode = WebSettings.LOAD_DEFAULT
                            wv.settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            cm.setAcceptThirdPartyCookies(wv, true)
                        }

                        val mainWebView = WebView(ctx).apply {
                            primaryWebViewRef = this
                            setBackgroundColor(android.graphics.Color.BLACK)
                            configureCommonSettings(this)

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    if (popupWebViewRef == null) progress = newProgress
                                }

                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    if (!isUserGesture) return false
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    closePopup()
                                    val child = WebView(ctx).apply {
                                        setBackgroundColor(android.graphics.Color.WHITE)
                                        configureCommonSettings(this)
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onProgressChanged(v: WebView?, p: Int) {
                                                progress = p
                                            }

                                            override fun onCloseWindow(window: WebView?) {
                                                closePopup()
                                                tryExtractCookies(manualClick = false)
                                            }
                                        }
                                        webViewClient = object : WebViewClient() {
                                            override fun shouldOverrideUrlLoading(
                                                v: WebView?,
                                                req: WebResourceRequest?
                                            ): Boolean {
                                                val scheme = req?.url?.scheme?.lowercase().orEmpty()
                                                return scheme != "https"
                                            }

                                            override fun onPageFinished(v: WebView?, url: String?) {
                                                super.onPageFinished(v, url)
                                                runCatching {
                                                    val h = android.net.Uri.parse(url.orEmpty()).host
                                                    if (!h.isNullOrBlank()) currentHost = h
                                                }
                                                tryExtractCookies(manualClick = false)
                                            }
                                        }
                                    }
                                    popupWebViewRef = child
                                    container.addView(child)
                                    transport.webView = child
                                    resultMsg.sendToTarget()
                                    hint = "正在第三方授权窗口登录，完成后将自动返回 X 页面"
                                    return true
                                }
                            }

                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                    return scheme != "https"
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    canGoBack = view?.canGoBack() == true
                                    if (popupWebViewRef == null) {
                                        runCatching {
                                            val h = android.net.Uri.parse(url.orEmpty()).host
                                            if (!h.isNullOrBlank()) currentHost = h
                                        }
                                        hint = "请完成 X 登录，成功后将自动提取凭证"
                                    }
                                    tryExtractCookies(manualClick = false)
                                }

                                override fun onReceivedError(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                    error: WebResourceError?
                                ) {
                                    super.onReceivedError(view, request, error)
                                    if (request?.isForMainFrame == true) {
                                        val desc = error?.description?.toString().orEmpty()
                                        hint = "页面加载失败（$desc），请检查代理或点「改用粘贴 Cookie」"
                                    }
                                }
                            }
                        }

                        container.addView(mainWebView)
                        clearXSession()
                        mainWebView.loadUrl(X_LOGIN_URL)
                        container
                    }
                )
            }

            HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(NeonColors.SurfaceSolid)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = hint,
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onSwitchToManual,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonColors.BorderStrong),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            Icons.Rounded.Key,
                            contentDescription = null,
                            tint = NeonColors.InkSoft,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("改用粘贴 Cookie", fontSize = 12.sp, color = NeonColors.Ink, maxLines = 1)
                    }
                    Button(
                        onClick = { tryExtractCookies(manualClick = true) },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = XBrandBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("已到首页，校验", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}
