package com.tiebatoolbox.android.bili.ui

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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tiebatoolbox.android.bili.core.BiliCookieParser
import com.tiebatoolbox.android.desk.ui.NeonColors

private const val BILI_LOGIN_URL =
    "https://passport.bilibili.com/h5-app/passport/login?gourl=https%3A%2F%2Fm.bilibili.com%2Fspace"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun BiliWebLoginDialog(
    onCredentialsCaptured: (cookie: String, csrf: String) -> Unit,
    onDismiss: () -> Unit
) {
    var progress by remember { mutableIntStateOf(0) }
    var captured by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf("请在 B 站官方登录页完成登录，登录成功后将自动提取 SESSDATA 与 bili_jct") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }

    fun clearSession() = clearLoginCookies("bilibili.com", listOf("www.bilibili.com", "m.bilibili.com", "api.bilibili.com", "passport.bilibili.com"), listOf("SESSDATA", "bili_jct", "DedeUserID", "DedeUserID__ckMd5", "sid"))

    fun tryExtractCookies(manualClick: Boolean = false) {
        if (captured) return
        val cm = CookieManager.getInstance()
        cm.flush()
        val combined = BiliCookieParser.mergeCookies(
            cm.getCookie("https://www.bilibili.com").orEmpty(),
            cm.getCookie("https://m.bilibili.com").orEmpty(),
            cm.getCookie("https://api.bilibili.com").orEmpty(),
            cm.getCookie("https://bilibili.com").orEmpty()
        )
        val parsed = runCatching { BiliCookieParser.parseRawCookie(combined) }.getOrNull()
        if (parsed != null) {
            captured = true
            onCredentialsCaptured(parsed.first, parsed.second)
        } else if (manualClick) {
            hint = "尚未检测到完整登录凭证（SESSDATA + bili_jct），请先完成 B 站登录后再点击读取"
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
            color = NeonColors.SurfaceSolid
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
                            Icon(Icons.Rounded.Close, contentDescription = "关闭", tint = NeonColors.Ink)
                        }
                        Spacer(modifier = Modifier.width(4.dp))
                        Column {
                            Text(
                                text = "网页登录 B 站账号",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                                color = NeonColors.Ink
                            )
                            Text(
                                text = "凭证仅存本机 Keystore 加密空间，直连 B 站官方接口",
                                fontSize = 11.sp,
                                color = NeonColors.Muted
                            )
                        }
                    }
                    IconButton(onClick = { webViewRef?.reload() }) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", tint = NeonColors.InkSoft)
                    }
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        modifier = Modifier.fillMaxWidth().height(2.dp),
                        color = NeonColors.Brand
                    )
                } else {
                    HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
                }

                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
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
                                    val scheme = request?.url?.scheme?.lowercase().orEmpty()
                                    return scheme != "http" && scheme != "https"
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    tryExtractCookies(manualClick = false)
                                }
                            }
                            webViewRef = this
                            clearSession()
                            loadUrl(BILI_LOGIN_URL)
                        }
                    }
                )

                HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = hint,
                        fontSize = 11.5.sp,
                        color = NeonColors.InkSoft,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Button(
                        onClick = { tryExtractCookies(manualClick = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Brand, contentColor = Color.White)
                    ) {
                        Text("立即读取凭证", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}
