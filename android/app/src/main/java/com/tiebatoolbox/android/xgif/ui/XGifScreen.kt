package com.tiebatoolbox.android.xgif.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard
import com.tiebatoolbox.android.xgif.core.XAccessMode
import com.tiebatoolbox.android.xgif.core.XGifQuality
import com.tiebatoolbox.android.xgif.core.XGifSavedItem

private val XSkyBlue = Color(0xFF1D9BF0)
private val XSkyTint = Color(0x2E1D9BF0)
private val XSkyBorder = Color(0x661D9BF0)

@Composable
fun XGifApp(
    vm: XGifViewModel = viewModel(),
    showManualCookieDialog: Boolean = false,
    onOpenWebLogin: () -> Unit = {},
    onOpenManualCookie: () -> Unit = {},
    onDismissManualCookie: () -> Unit = {},
    onOpenThemeSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsState()
    val pickVideo = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.convertLocalVideo(uri)
    }
    val context = LocalContext.current

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            XGifHeaderBar(
                mode = state.mode,
                account = state.account,
                verifying = state.isVerifyingAccount,
                onOpenTheme = onOpenThemeSettings
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "xgif-mode") {
                XGifModeCard(
                    state = state,
                    onModeChange = vm::setMode,
                    onWebLogin = onOpenWebLogin,
                    onManualCookie = onOpenManualCookie,
                    onLogout = vm::logoutAccount
                )
            }

            item(key = "xgif-input") {
                XGifDownloadCard(
                    state = state,
                    onInputChange = vm::updateInput,
                    onPaste = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (clip.isNotBlank()) {
                            vm.appendPastedText(clip)
                        } else {
                            Toast.makeText(context, "剪贴板中没有文本", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onClear = vm::clearInput,
                    onQualityChange = vm::setQuality,
                    onKeepMp4Toggle = vm::setKeepMp4,
                    onQuotedToggle = vm::setIncludeQuoted,
                    onVideoMode = vm::setVideoMode,
                    onClip = vm::setClip,
                    onPickVideo = { pickVideo.launch(arrayOf("video/*")) },
                    onStart = vm::startDownload,
                    onStop = vm::stopDownload
                )
            }

            item(key = "xgif-status") {
                XGifStatusCard(state = state)
            }

            if (state.savedItems.isNotEmpty()) {
                item(key = "xgif-saved-header") {
                    Text(
                        text = "本次保存记录（${state.savedItems.size}）",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = NeonColors.InkSoft,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                items(items = state.savedItems, key = { it.id }) { item ->
                    XGifSavedCard(
                        item = item,
                        onOpen = { openGifUri(context, item.contentUri) },
                        onShare = { shareGifUri(context, item.contentUri) }
                    )
                }
            }

            if (state.logs.isNotEmpty()) {
                item(key = "xgif-logs") {
                    XGifLogCard(state = state)
                }
            }

            item(key = "xgif-bottom-spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showManualCookieDialog) {
        XManualCookieDialog(
            onSubmit = { raw ->
                onDismissManualCookie()
                vm.saveAccountFromRawCookie(raw) { _, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = onDismissManualCookie
        )
    }
}

@Composable
private fun XGifHeaderBar(
    mode: XAccessMode,
    account: com.tiebatoolbox.android.xgif.core.XAccount?,
    verifying: Boolean,
    onOpenTheme: () -> Unit
) {
    FrostedBar {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = XSkyTint,
                    border = BorderStroke(1.dp, XSkyBorder),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.GifBox,
                            contentDescription = null,
                            tint = XSkyBlue,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "X 动图下载",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (mode == XAccessMode.LOGIN && account?.temporary == false && !verifying) NeonColors.EmeraldTint else XSkyTint,
                            border = BorderStroke(
                                1.dp,
                                if (mode == XAccessMode.LOGIN && account?.temporary == false && !verifying) NeonColors.EmeraldBorder else XSkyBorder
                            )
                        ) {
                            Text(
                                text = when {
                                    verifying -> "校验中"
                                    mode == XAccessMode.GUEST -> "免登录"
                                    account == null -> "未绑定"
                                    account.temporary -> "未验证"
                                    else -> "已绑定"
                                },
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = if (mode == XAccessMode.LOGIN && account?.temporary == false && !verifying) NeonColors.Emerald else XSkyBlue,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "动图提取 · 视频截取 · 循环 GIF",
                        fontSize = 11.5.sp,
                        color = NeonColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = onOpenTheme) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = "主题与磨砂设置",
                        tint = NeonColors.InkSoft
                    )
                }
            }
            HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
        }
    }
}

@Composable
private fun XGifModeCard(
    state: XGifUiState,
    onModeChange: (XAccessMode) -> Unit,
    onWebLogin: () -> Unit,
    onManualCookie: () -> Unit,
    onLogout: () -> Unit
) {
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "工作形态",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink
                )
                Text(
                    text = "选择访问方式",
                    fontSize = 11.sp,
                    color = NeonColors.Muted
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(NeonColors.SegmentTrack)
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (m in XAccessMode.entries) {
                    val selected = state.mode == m
                    Surface(
                        shape = RoundedCornerShape(9.dp),
                        color = if (selected) NeonColors.SegmentActive else Color.Transparent,
                        border = if (selected) BorderStroke(1.dp, if (m == XAccessMode.LOGIN) NeonColors.EmeraldBorder else XSkyBorder) else null,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(9.dp))
                            .clickable(enabled = !state.isBusy) { onModeChange(m) }
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 8.dp, horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (m == XAccessMode.GUEST) Icons.Rounded.Public else Icons.Rounded.LockOpen,
                                contentDescription = null,
                                tint = if (selected) {
                                    if (m == XAccessMode.LOGIN) NeonColors.Emerald else XSkyBlue
                                } else NeonColors.Muted,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(5.dp))
                            Text(
                                text = m.label,
                                fontSize = 12.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                color = if (selected) NeonColors.Ink else NeonColors.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            if (state.mode == XAccessMode.GUEST) {
                Text(
                    text = "当前为免登录形态：无需账号或 Cookie，直接读取公开推文预览并下载转换 GIF。",
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted,
                    lineHeight = 16.sp
                )
            } else {
                val acc = state.account
                if (acc != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = NeonColors.EmeraldTint,
                        border = BorderStroke(1.dp, NeonColors.EmeraldBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(NeonColors.Emerald)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (acc.temporary) "临时会话 · 未验证" else "已绑定 ${acc.displayLabel}",
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = NeonColors.Ink
                                )
                                Text(
                                    text = if (acc.temporary) "校验接口 404 · 仅本次使用，未保存" else "本机加密保存 · ${acc.updatedAt}",
                                    fontSize = 11.sp,
                                    color = NeonColors.Muted
                                )
                            }
                            IconButton(
                                onClick = onLogout,
                                enabled = !state.isBusy,
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteOutline,
                                    contentDescription = "清除凭证",
                                    tint = NeonColors.Rose,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "请先网页登录 X。仅可读取当前账号有权查看的帖子，绑定后凭证在本机加密保存。",
                        fontSize = 11.5.sp,
                        color = NeonColors.Muted,
                        lineHeight = 16.sp
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onWebLogin,
                        enabled = !state.isBusy && !state.isVerifyingAccount,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = XSkyBlue,
                            contentColor = Color.White
                        ),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text(if (acc == null) "网页登录 X" else "重新登录", fontSize = 12.5.sp)
                    }
                    OutlinedButton(
                        onClick = onManualCookie,
                        enabled = !state.isBusy && !state.isVerifyingAccount,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonColors.BorderStrong),
                        contentPadding = PaddingValues(vertical = 8.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = NeonColors.InkSoft, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(5.dp))
                        Text("粘贴 Cookie", fontSize = 12.5.sp, color = NeonColors.Ink)
                    }
                }
            }
        }
    }
}

@Composable
private fun XGifDownloadCard(
    state: XGifUiState,
    onInputChange: (String) -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onQualityChange: (XGifQuality) -> Unit,
    onKeepMp4Toggle: (Boolean) -> Unit,
    onQuotedToggle: (Boolean) -> Unit,
    onVideoMode: (Boolean) -> Unit,
    onClip: (String, String) -> Unit,
    onPickVideo: () -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val count = state.parsedIds.size

    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "推文链接（已识别 $count 条）",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink
                )
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(
                        onClick = onPaste,
                        enabled = !state.isBusy,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = XSkyBlue, modifier = Modifier.size(15.dp))
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("粘贴", fontSize = 12.sp, color = XSkyBlue)
                    }
                    if (state.input.isNotEmpty()) {
                        TextButton(
                            onClick = onClear,
                            enabled = !state.isBusy,
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = null, tint = NeonColors.Muted, modifier = Modifier.size(15.dp))
                            Text("清空", fontSize = 12.sp, color = NeonColors.Muted)
                        }
                    }
                }
            }

            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                .background(NeonColors.SegmentTrack).padding(3.dp)) {
                for (video in listOf(false, true)) {
                    val selected = video == state.videoMode
                    Box(Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                        .background(if (selected) XSkyTint else Color.Transparent)
                        .clickable(enabled = !state.isBusy) { onVideoMode(video) }
                        .padding(vertical = 10.dp), contentAlignment = Alignment.Center) {
                        Text(if (video) "视频转 GIF" else "提取动图",
                            color = if (selected) XSkyBlue else NeonColors.Muted,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, fontSize = 14.sp)
                    }
                }
            }
            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                enabled = !state.isBusy,
                placeholder = {
                    Text(
                        "粘贴一条或多条 x.com / twitter.com 帖子链接（换行或空格分隔，自动去重）",
                        fontSize = 12.sp
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(12.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = NeonColors.Ink,
                    unfocusedTextColor = NeonColors.Ink,
                    focusedBorderColor = XSkyBlue,
                    unfocusedBorderColor = NeonColors.BorderStrong,
                    cursorColor = XSkyBlue
                )
            )

            if (state.videoMode) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ClipField("开始时间（秒）", state.clipStart, !state.isBusy, Modifier.weight(1f)) {
                        onClip(it, state.clipLength)
                    }
                    ClipField("截取时长（秒）", state.clipLength, !state.isBusy, Modifier.weight(1f)) {
                        onClip(state.clipStart, it)
                    }
                }
                Text(
                    if (state.clip == null) "开始时间需为非负数，时长为 0.1 到 30 秒，最多两位小数。"
                    else "每段最多 30 秒，到片尾自动结束。单个源视频上限 128 MB。保留 MP4 时保存 X 完整原视频。",
                    color = if (state.clip == null) NeonColors.Rose else NeonColors.Muted,
                    fontSize = 12.sp, lineHeight = 17.sp
                )
            }
            Text(
                text = "导出画质（${state.quality.detail}）",
                fontSize = 12.sp,
                color = NeonColors.Muted
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                for (q in XGifQuality.entries) {
                    val selected = state.quality == q
                    FilterChip(
                        selected = selected,
                        enabled = !state.isBusy,
                        onClick = { onQualityChange(q) },
                        label = { Text(q.label, fontSize = 12.sp) },
                        modifier = Modifier.weight(1f),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = XSkyTint,
                            selectedLabelColor = XSkyBlue,
                            labelColor = NeonColors.InkSoft
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = !state.isBusy,
                            selected = selected,
                            borderColor = NeonColors.Border,
                            selectedBorderColor = XSkyBorder
                        )
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = state.keepMp4,
                    enabled = !state.isBusy,
                    onClick = { onKeepMp4Toggle(!state.keepMp4) },
                    label = { Text("同时保留 MP4", fontSize = 11.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonColors.EmeraldTint,
                        selectedLabelColor = NeonColors.Emerald,
                        labelColor = NeonColors.InkSoft
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = !state.isBusy,
                        selected = state.keepMp4,
                        borderColor = NeonColors.Border,
                        selectedBorderColor = NeonColors.EmeraldBorder
                    )
                )
                FilterChip(
                    selected = state.includeQuoted,
                    enabled = !state.isBusy,
                    onClick = { onQuotedToggle(!state.includeQuoted) },
                    label = { Text(if (state.videoMode) "包含引用帖视频" else "包含引用帖动图", fontSize = 11.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonColors.AmberTint,
                        selectedLabelColor = NeonColors.Amber,
                        labelColor = NeonColors.InkSoft
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = !state.isBusy,
                        selected = state.includeQuoted,
                        borderColor = NeonColors.Border,
                        selectedBorderColor = NeonColors.AmberBorder
                    )
                )
            }

            if (state.isBusy) {
                Button(
                    onClick = onStop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonColors.Rose,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("停止处理", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            } else {
                Button(
                    onClick = onStart,
                    enabled = count > 0 && !state.isVerifyingAccount && (!state.videoMode || state.clip != null),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = XSkyBlue,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(19.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = (if (state.videoMode) "提取 X 视频并转 GIF" else "开始下载并转 GIF") +
                            if (count > 0) "（$count 条）" else "",
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
                if (state.videoMode) {
                    OutlinedButton(
                        onClick = onPickVideo,
                        enabled = state.clip != null && !state.isVerifyingAccount,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) { Text("选择手机视频并转换", color = XSkyBlue) }
                }
            }
        }
    }
}

@Composable
private fun ClipField(label: String, value: String, enabled: Boolean, modifier: Modifier, change: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = change, enabled = enabled, singleLine = true, modifier = modifier,
        label = { Text(label, fontSize = 12.sp, color = NeonColors.Muted) },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        shape = RoundedCornerShape(10.dp),
        colors = OutlinedTextFieldDefaults.colors(
            focusedTextColor = NeonColors.Ink, unfocusedTextColor = NeonColors.Ink,
            focusedBorderColor = XSkyBlue, unfocusedBorderColor = NeonColors.BorderStrong,
            cursorColor = XSkyBlue
        )
    )
}

@Composable
private fun XGifStatusCard(state: XGifUiState) {
    val accent = when (state.statusTone) {
        XGifTone.SUCCESS -> NeonColors.Emerald
        XGifTone.WARN -> NeonColors.Amber
        XGifTone.ERROR -> NeonColors.Rose
        XGifTone.BUSY -> XSkyBlue
        XGifTone.READY -> NeonColors.InkSoft
    }
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.isBusy) {
                if (state.progressTotal > 0) {
                    LinearProgressIndicator(
                        progress = { state.progressCurrent.toFloat() / state.progressTotal.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = XSkyBlue,
                        trackColor = NeonColors.SegmentTrack
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = XSkyBlue,
                        trackColor = NeonColors.SegmentTrack
                    )
                }
            }
            Row(verticalAlignment = Alignment.Top) {
                if (state.statusTone == XGifTone.SUCCESS) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = NeonColors.Emerald,
                        modifier = Modifier
                            .padding(top = 1.dp, end = 6.dp)
                            .size(16.dp)
                    )
                }
                Text(
                    text = state.statusText,
                    fontSize = 12.5.sp,
                    color = accent,
                    lineHeight = 18.sp
                )
            }
        }
    }
}

@Composable
private fun XGifSavedCard(
    item: XGifSavedItem,
    onOpen: () -> Unit,
    onShare: () -> Unit
) {
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.fileName,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NeonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val sizeKb = (item.sizeBytes / 1024L).coerceAtLeast(1L)
                val sizeStr = if (sizeKb >= 1024L) String.format("%.1f MB", sizeKb / 1024.0) else "$sizeKb KB"
                Text(
                    text = "${item.modeLabel} · $sizeStr" + if (item.hasMp4) " · 含 MP4" else "",
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted
                )
            }
            IconButton(onClick = onOpen, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                    contentDescription = "相册查看",
                    tint = NeonColors.InkSoft,
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(onClick = onShare, modifier = Modifier.size(34.dp)) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "分享动图",
                    tint = XSkyBlue,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

@Composable
private fun XGifLogCard(state: XGifUiState) {
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(13.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = "任务记录",
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = NeonColors.Ink
            )
            for (entry in state.logs.takeLast(18)) {
                Text(
                    text = "[${entry.time}] ${entry.text}",
                    fontSize = 11.5.sp,
                    color = if (entry.isError) NeonColors.Rose else NeonColors.Muted,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun XManualCookieDialog(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var raw by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        title = { Text("手动粘贴 X Cookie", fontWeight = FontWeight.Bold, color = NeonColors.Ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "只使用本人的 X Cookie，凭证仅发送给 X。验证成功后在本机加密保存。校验接口返回 404 时仅在本次运行中临时使用。",
                    fontSize = 12.sp,
                    color = NeonColors.InkSoft,
                    lineHeight = 17.sp
                )
                OutlinedTextField(
                    value = raw,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    onValueChange = { raw = it },
                    placeholder = { Text("auth_token=...; ct0=...", fontSize = 12.sp) },
                    minLines = 3,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NeonColors.Ink,
                        unfocusedTextColor = NeonColors.Ink,
                        focusedBorderColor = XSkyBlue,
                        unfocusedBorderColor = NeonColors.BorderStrong
                    )
                )
                TextButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        if (clip.isNotBlank()) raw = clip.trim()
                        else Toast.makeText(context, "剪贴板中没有文本", Toast.LENGTH_SHORT).show()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)
                ) {
                    Icon(Icons.Rounded.ContentPaste, contentDescription = null, tint = XSkyBlue, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("从剪贴板粘贴", fontSize = 12.sp, color = XSkyBlue)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(raw) },
                enabled = raw.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = XSkyBlue, contentColor = Color.White)
            ) { Text("校验并使用") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = NeonColors.Muted) }
        }
    )
}

private fun openGifUri(context: Context, uriStr: String) {
    runCatching {
        val uri = Uri.parse(uriStr)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "image/gif")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }.onFailure {
        Toast.makeText(context, "无法打开 GIF，请检查文件是否存在或安装图片查看器", Toast.LENGTH_SHORT).show()
    }
}

private fun shareGifUri(context: Context, uriStr: String) {
    runCatching {
        val uri = Uri.parse(uriStr)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/gif"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享 GIF 动图").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }.onFailure {
        Toast.makeText(context, "分享失败：${it.message}", Toast.LENGTH_SHORT).show()
    }
}
