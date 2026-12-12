package com.tiebatoolbox.android.sign.ui

import android.annotation.SuppressLint
import android.webkit.CookieManager
import com.tiebatoolbox.android.clearLoginCookies
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tiebatoolbox.android.sign.core.CookieParser

private const val BAIDU_LOGIN_URL =
    "https://wappass.baidu.com/passport/?login&u=https%3A%2F%2Ftieba.baidu.com%2F"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginDialog(
    onCredentialsCaptured: (bduss: String, stoken: String) -> Unit,
    onDismiss: () -> Unit
) {
    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("请在百度官方登录页完成登录，登录成功后将自动提取 BDUSS 凭证") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun clearSession() = clearLoginCookies("baidu.com", listOf("tieba.baidu.com", "wappass.baidu.com", "passport.baidu.com", "www.baidu.com"), listOf("BDUSS", "BDUSS_BFESS", "STOKEN", "STOKEN_BFESS", "PTOKEN", "PTOKEN_BFESS", "PSTM", "UBI"))

    fun tryExtractCookies(manualClick: Boolean = false) {
        if (captured) return
        val cm = CookieManager.getInstance()
        cm.flush()
        val combined = listOf(
            cm.getCookie("https://tieba.baidu.com").orEmpty(),
            cm.getCookie("https://baidu.com").orEmpty(),
            cm.getCookie("https://wappass.baidu.com").orEmpty()
        ).filter { it.isNotBlank() }.joinToString("; ")

        val parsed = try {
            CookieParser.parseCredentials(combined)
        } catch (_: Exception) {
            null
        }
        if (parsed != null) {
            captured = true
            // Clear WebView cookies so adding a second account later starts fresh
            onCredentialsCaptured(parsed.first, parsed.second)
        } else if (manualClick) {
            hint = "尚未检测到 BDUSS，请先完成百度账号登录后再点击「立即读取凭证」"
        }
    }

    DisposableEffect(Unit) {
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        onDispose {
            captured = true
            webViewRef?.stopLoading()
            webViewRef?.destroy()
            clearSession()
            webViewRef = null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = SignColors.SurfaceSolid
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = SignColors.Ink)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "网页登录百度账号",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = SignColors.Ink
                            )
                            Text(
                                text = "凭证仅保存在本机，直连百度官方接口",
                                fontSize = 11.sp,
                                color = SignColors.Muted
                            )
                        }
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = SignColors.InkSoft)
                    }
                    Button(
                        onClick = { tryExtractCookies(manualClick = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald)
                    ) {
                        Text("读取凭证", fontSize = 12.5.sp)
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp),
                        color = SignColors.Emerald,
                        trackColor = SignColors.EmeraldTint
                    )
                } else {
                    HorizontalDivider(color = SignColors.Border)
                }

                Surface(color = SignColors.EmeraldTint, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = hint,
                        fontSize = 11.5.sp,
                        color = SignColors.EmeraldDark,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }

                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            webViewRef = this
                            settings.javaScriptEnabled = true
                            settings.allowFileAccess = false
                            settings.allowContentAccess = false
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val scheme = request?.url?.scheme ?: return false
                                    // Keep inside WebView for http/https; block tieba app scheme hijacking during login
                                    return scheme != "http" && scheme != "https"
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    tryExtractCookies(manualClick = false)
                                }
                            }
                            clearSession()
                            loadUrl(BAIDU_LOGIN_URL)
                        }
                    }
                )
            }
        }
    }
}
