package com.tiebatoolbox.android.bili.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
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
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.bili.core.BiliAccount
import com.tiebatoolbox.android.bili.core.BiliRunRecord
import com.tiebatoolbox.android.bili.core.BiliStepLog
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard

private val BiliPink = Color(0xFFFB7299)
private val BiliCyan = Color(0xFF23ADE5)

@Composable
fun BiliExpApp(
    vm: BiliViewModel = viewModel(),
    onOpenThemeSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current

    var showWebLogin by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showScheduleDialog by remember { mutableStateOf(false) }
    var showLogsDialog by remember { mutableStateOf(false) }
    var showNoticeDialog by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<BiliAccount?>(null) }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            BiliHeaderBar(
                scheduleEnabled = state.scheduleEnabled,
                onOpenTheme = onOpenThemeSettings,
                onShowNotice = { showNoticeDialog = true },
                onShowSchedule = { showScheduleDialog = true },
                onShowLogs = { showLogsDialog = true }
            )
        },
        bottomBar = {
            BiliStatusFooter(state = state)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "bili-account") {
                BiliAccountCard(
                    state = state,
                    onSelectAccount = vm::selectAccount,
                    onWebLogin = { showWebLogin = true },
                    onManualLogin = { showManualDialog = true },
                    onRequestDelete = { pendingDelete = it }
                )
            }

            item(key = "bili-coin-config") {
                BiliCoinConfigCard(
                    state = state,
                    onTargetCoinsChange = { c -> vm.updateConfig { it.copy(targetCoins = c) } },
                    onWatchToggle = { on -> vm.updateConfig { it.copy(enableWatch = on) } },
                    onShareToggle = { on -> vm.updateConfig { it.copy(enableShare = on) } },
                    onCoinWithLikeToggle = { on -> vm.updateConfig { it.copy(coinWithLike = on) } },
                    onReserveCoinsChange = { r -> vm.updateConfig { it.copy(reserveCoins = r) } },
                    onCustomBvidsChange = { bv -> vm.updateConfig { it.copy(customBvids = bv) } }
                )
            }

            item(key = "bili-action") {
                BiliActionCard(
                    state = state,
                    onRunCurrent = vm::runCurrentAccount,
                    onRunAll = vm::runAllAccounts,
                    onRefresh = vm::refreshStatus,
                    onStop = vm::stopTask
                )
            }

            item(key = "bili-kpi") {
                BiliKpiGrid(state = state)
            }

            item(key = "bili-tasks") {
                BiliTaskChecklistCard(state = state)
            }

            if (state.liveLogs.isNotEmpty()) {
                item(key = "bili-live-logs") {
                    BiliLiveLogCard(logs = state.liveLogs)
                }
            }

            item(key = "bili-bottom-spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showWebLogin) {
        BiliWebLoginDialog(
            onCredentialsCaptured = { cookie, csrf ->
                showWebLogin = false
                vm.addOrUpdateAccount(cookie, csrf) { _, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showWebLogin = false }
        )
    }

    if (showManualDialog) {
        BiliManualCookieDialog(
            onSubmit = { raw ->
                showManualDialog = false
                vm.addOrUpdateAccountFromRaw(raw) { _, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showManualDialog = false }
        )
    }

    if (showScheduleDialog) {
        BiliScheduleDialog(
            enabled = state.scheduleEnabled,
            hour = state.scheduleHour,
            minute = state.scheduleMinute,
            onSave = { en, h, m ->
                showScheduleDialog = false
                if (en && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    val granted = ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS
                    ) == PackageManager.PERMISSION_GRANTED
                    if (!granted) {
                        notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                vm.updateSchedule(en, h, m)
                Toast.makeText(
                    context,
                    if (en) String.format("已开启每日 %02d:%02d 自动领 B 站经验", h, m) else "已关闭 B 站每日定时任务",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showScheduleDialog = false }
        )
    }

    if (showLogsDialog) {
        BiliHistoryLogsDialog(logs = state.historyLogs, onDismiss = { showLogsDialog = false })
    }

    if (showNoticeDialog) {
        BiliPrivacyNoticeDialog(onDismiss = { showNoticeDialog = false })
    }

    val delTarget = pendingDelete
    if (delTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = NeonColors.SurfaceSolid,
            title = { Text("移除本地 B 站账号", fontWeight = FontWeight.Bold, color = NeonColors.Ink) },
            text = { Text("确定要从本机移除「${delTarget.uname}」的 Cookie 凭证吗？（不会影响 B 站账号本身）", color = NeonColors.InkSoft) },
            confirmButton = {
                Button(
                    onClick = {
                        vm.removeAccount(delTarget.id)
                        pendingDelete = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Rose)
                ) { Text("确认移除") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消") }
            }
        )
    }
}

@Composable
private fun BiliHeaderBar(
    scheduleEnabled: Boolean,
    onOpenTheme: () -> Unit,
    onShowNotice: () -> Unit,
    onShowSchedule: () -> Unit,
    onShowLogs: () -> Unit
) {
    FrostedBar {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BiliTvMark(modifier = Modifier.size(34.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "B站每日经验",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Ink,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        BiliPillTag(
                            text = "氖猫版",
                            fg = NeonColors.BrandText,
                            bg = NeonColors.BrandTint,
                            border = NeonColors.BrandBorder
                        )
                    }
                    Text(
                        text = "登录/观看/可调投币/分享 · 本地加密直连",
                        fontSize = 11.sp,
                        color = NeonColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onOpenTheme, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Palette, contentDescription = "主题与磨砂设置", tint = NeonColors.BrandText, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onShowNotice, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Campaign, contentDescription = "隐私与开源声明", tint = BiliPink, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onShowSchedule, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = "定时自动领经验",
                        tint = if (scheduleEnabled) NeonColors.Emerald else NeonColors.InkSoft,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onShowLogs, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.History, contentDescription = "执行记录", tint = NeonColors.InkSoft, modifier = Modifier.size(19.dp))
                }
            }
            HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
        }
    }
}

@Composable
private fun BiliTvMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(BiliPink, BiliCyan),
                start = Offset.Zero,
                end = Offset(w, h)
            ),
            cornerRadius = CornerRadius(w * 0.26f, h * 0.26f)
        )
        // Little TV antennas
        drawLine(Color.White, Offset(w * 0.34f, h * 0.24f), Offset(w * 0.44f, h * 0.34f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
        drawLine(Color.White, Offset(w * 0.66f, h * 0.24f), Offset(w * 0.56f, h * 0.34f), strokeWidth = w * 0.06f, cap = StrokeCap.Round)
        // TV frame
        drawRoundRect(
            color = Color(0xF5FFFFFF),
            topLeft = Offset(w * 0.20f, h * 0.34f),
            size = androidx.compose.ui.geometry.Size(w * 0.60f, h * 0.44f),
            cornerRadius = CornerRadius(w * 0.12f, h * 0.12f),
            style = Stroke(width = w * 0.07f)
        )
        // Cute eyes
        drawCircle(Color.White, radius = w * 0.055f, center = Offset(w * 0.39f, h * 0.54f))
        drawCircle(Color.White, radius = w * 0.055f, center = Offset(w * 0.61f, h * 0.54f))
    }
}

@Composable
private fun BiliAccountCard(
    state: BiliUiState,
    onSelectAccount: (String) -> Unit,
    onWebLogin: () -> Unit,
    onManualLogin: () -> Unit,
    onRequestDelete: (BiliAccount) -> Unit
) {
    FrostedCard(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("B 站账号", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = NeonColors.Ink)
                if (state.scheduleEnabled) {
                    BiliPillTag(
                        text = String.format("每日 %02d:%02d 自动领", state.scheduleHour, state.scheduleMinute),
                        fg = NeonColors.Emerald,
                        bg = NeonColors.EmeraldTint,
                        border = NeonColors.EmeraldBorder
                    )
                }
            }

            val active = state.activeAccount
            if (active != null) {
                val st = state.accountStatus
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonColors.SurfaceAlt,
                    border = BorderStroke(1.dp, NeonColors.Border)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = st?.uname?.takeIf { it.isNotBlank() } ?: active.uname,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = NeonColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (st != null && st.isLogin) {
                                    BiliPillTag(
                                        text = "Lv.${st.stats.currentLevel}",
                                        fg = BiliPink,
                                        bg = BiliPink.copy(alpha = 0.16f),
                                        border = BiliPink.copy(alpha = 0.36f)
                                    )
                                }
                            }
                            val sub = when {
                                st != null && st.isLogin && !st.stats.isMaxLevel ->
                                    "经验 ${st.stats.currentExp}/${st.stats.nextExp} · 满额约 ${st.stats.estimatedDaysMax} 天升级"
                                st != null && st.isLogin && st.stats.isMaxLevel ->
                                    "经验 ${st.stats.currentExp} (Lv.6 已满级)"
                                active.lastRunSummary.isNotBlank() ->
                                    "上次：${active.lastRunSummary}"
                                else ->
                                    "SESSDATA：${active.maskedSessdata}"
                            }
                            Text(
                                text = sub,
                                fontSize = 11.5.sp,
                                color = NeonColors.Muted,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        IconButton(
                            onClick = { onRequestDelete(active) },
                            enabled = !state.isBusy,
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "移除账号",
                                tint = if (!state.isBusy) NeonColors.Muted else NeonColors.Faint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }

                if (state.accounts.size > 1) {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(state.accounts, key = { it.id }) { acc ->
                            FilterChip(
                                selected = acc.id == active.id,
                                enabled = !state.isBusy,
                                onClick = { onSelectAccount(acc.id) },
                                label = { Text(acc.uname, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.Transparent,
                                    labelColor = NeonColors.InkSoft,
                                    selectedContainerColor = NeonColors.BrandTint,
                                    selectedLabelColor = NeonColors.BrandText
                                )
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "尚未添加 B 站账号。凭证经 Android Keystore (AES-256-GCM) 加密保存在本机私有目录，仅直连 B 站官方接口。安全提示：已 Root 设备存在凭证被恶意特权程序窃取的风险，请勿在已 Root 手机长期保存 Cookie。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = NeonColors.Muted
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = onWebLogin,
                    enabled = !state.isBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp), tint = BiliPink)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text(
                        text = if (active == null) "网页登录获取" else "添加/更新账号",
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
                OutlinedButton(
                    onClick = onManualLogin,
                    enabled = !state.isBusy,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp)
                ) {
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp), tint = BiliCyan)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("粘贴 Cookie", fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun BiliCoinConfigCard(
    state: BiliUiState,
    onTargetCoinsChange: (Int) -> Unit,
    onWatchToggle: (Boolean) -> Unit,
    onShareToggle: (Boolean) -> Unit,
    onCoinWithLikeToggle: (Boolean) -> Unit,
    onReserveCoinsChange: (Int) -> Unit,
    onCustomBvidsChange: (String) -> Unit
) {
    val cfg = state.config
    var expandedAdvanced by remember { mutableStateOf(false) }

    FrostedCard(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("每日投币数量", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = NeonColors.Ink)
                Text(
                    text = if (cfg.targetCoins == 0) "不投币（仅免费任务）" else "目标 ${cfg.targetCoins} 枚（+${cfg.targetCoins * 10} 经验）",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (cfg.targetCoins > 0) NeonColors.Amber else NeonColors.Muted
                )
            }

            // 0..5 selectable coin chips
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NeonColors.SegmentTrack)
                    .border(1.dp, NeonColors.Border, RoundedCornerShape(10.dp))
                    .padding(3.dp),
                horizontalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                for (n in 0..5) {
                    val selected = cfg.targetCoins == n
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (selected) NeonColors.SegmentActive else Color.Transparent)
                            .then(if (selected) Modifier.border(1.dp, NeonColors.BorderStrong, RoundedCornerShape(7.dp)) else Modifier)
                            .clickable(enabled = !state.isBusy) { onTargetCoinsChange(n) }
                            .padding(vertical = 7.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${n}币",
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            color = if (selected) (if (n == 0) NeonColors.BrandText else NeonColors.Amber) else NeonColors.Muted,
                            maxLines = 1
                        )
                    }
                }
            }

            // Quick toggles row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CompactToggle("观看 +5", cfg.enableWatch, !state.isBusy, onWatchToggle)
                CompactToggle("分享 +5", cfg.enableShare, !state.isBusy, onShareToggle)
                CompactToggle("投币顺赞", cfg.coinWithLike, !state.isBusy && cfg.targetCoins > 0, onCoinWithLikeToggle)
            }

            // Expandable advanced coin options
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { expandedAdvanced = !expandedAdvanced }
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "进阶投币设置（保留硬币底线：${cfg.reserveCoins} · 自定义 BV 号）",
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Icon(
                    imageVector = if (expandedAdvanced) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                    contentDescription = null,
                    tint = NeonColors.Muted,
                    modifier = Modifier.size(18.dp)
                )
            }

            AnimatedVisibility(visible = expandedAdvanced) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = if (cfg.reserveCoins == 0) "" else cfg.reserveCoins.toString(),
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(6)
                            onReserveCoinsChange(digits.toIntOrNull() ?: 0)
                        },
                        enabled = !state.isBusy,
                        singleLine = true,
                        label = { Text("保留硬币底线（低于此值不投币，默认 0）", fontSize = 12.sp) },
                        placeholder = { Text("例如 100", fontSize = 12.5.sp, color = NeonColors.Faint) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NeonColors.Ink,
                            unfocusedTextColor = NeonColors.Ink,
                            cursorColor = NeonColors.BrandText,
                            focusedBorderColor = NeonColors.BrandText,
                            unfocusedBorderColor = NeonColors.Border,
                            focusedContainerColor = NeonColors.SurfaceAlt,
                            unfocusedContainerColor = NeonColors.SurfaceAlt
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = cfg.customBvids,
                        onValueChange = onCustomBvidsChange,
                        enabled = !state.isBusy,
                        singleLine = true,
                        label = { Text("优先投币 BV 号（可选，多个逗号分隔）", fontSize = 12.sp) },
                        placeholder = { Text("留空则自动从热门视频挑选（跳过本人投稿）", fontSize = 12.sp, color = NeonColors.Faint) },
                        shape = RoundedCornerShape(10.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = NeonColors.Ink,
                            unfocusedTextColor = NeonColors.Ink,
                            cursorColor = NeonColors.BrandText,
                            focusedBorderColor = NeonColors.BrandText,
                            unfocusedBorderColor = NeonColors.Border,
                            focusedContainerColor = NeonColors.SurfaceAlt,
                            unfocusedContainerColor = NeonColors.SurfaceAlt
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
private fun CompactToggle(
    label: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.clickable(enabled = enabled) { onCheckedChange(!checked) }
    ) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = NeonColors.Brand
            ),
            modifier = Modifier.height(26.dp)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(text = label, fontSize = 11.5.sp, color = if (enabled) NeonColors.InkSoft else NeonColors.Faint)
    }
}

@Composable
private fun BiliActionCard(
    state: BiliUiState,
    onRunCurrent: () -> Unit,
    onRunAll: () -> Unit,
    onRefresh: () -> Unit,
    onStop: () -> Unit
) {
    FrostedCard(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!state.isBusy) {
                    Button(
                        onClick = onRunCurrent,
                        enabled = state.activeAccount != null,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BiliPink, contentColor = Color.White),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("一键获取今日经验", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = state.activeAccount != null,
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新进度", modifier = Modifier.size(18.dp))
                    }
                } else {
                    OutlinedButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, NeonColors.RoseBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = NeonColors.RoseTint,
                            contentColor = NeonColors.Rose
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("停止执行", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (!state.isBusy && state.accounts.size > 1) {
                OutlinedButton(
                    onClick = onRunAll,
                    shape = RoundedCornerShape(9.dp),
                    border = BorderStroke(1.dp, NeonColors.BrandBorder),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = NeonColors.BrandTint,
                        contentColor = NeonColors.BrandText
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("全部 ${state.accounts.size} 个 B 站账号一键执行", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            AnimatedVisibility(visible = state.isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape),
                    color = BiliPink,
                    trackColor = BiliPink.copy(alpha = 0.20f)
                )
            }
        }
    }
}

@Composable
private fun BiliKpiGrid(state: BiliUiState) {
    val st = state.accountStatus?.takeIf { it.isLogin }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        BiliKpiTile(
            label = "今日经验",
            value = if (st != null) "${st.stats.todayExp}/65" else "0/65",
            accent = BiliPink,
            valueColor = if (st != null && st.stats.todayExp >= 60) NeonColors.Emerald else NeonColors.Ink,
            modifier = Modifier.weight(1f)
        )
        BiliKpiTile(
            label = "今日投币",
            value = if (st != null) "${st.reward.coinsTossedToday}/${state.config.targetCoins}" else "0/${state.config.targetCoins}",
            accent = NeonColors.Amber,
            valueColor = NeonColors.Amber,
            modifier = Modifier.weight(1f)
        )
        BiliKpiTile(
            label = "硬币余额",
            value = if (st != null) "${st.money.toInt()}" else "—",
            accent = BiliCyan,
            valueColor = NeonColors.Ink,
            modifier = Modifier.weight(1f)
        )
        BiliKpiTile(
            label = "当前等级",
            value = if (st != null) "Lv.${st.stats.currentLevel}" else "—",
            accent = NeonColors.Emerald,
            valueColor = NeonColors.Emerald,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun BiliKpiTile(
    label: String,
    value: String,
    accent: Color,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    FrostedCard(modifier = modifier, shape = RoundedCornerShape(12.dp)) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().height(3.dp).background(accent))
            Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 9.dp)) {
                Text(label, fontSize = 11.sp, color = NeonColors.Muted, maxLines = 1)
                Spacer(modifier = Modifier.height(3.dp))
                Text(value, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1)
            }
        }
    }
}

@Composable
private fun BiliTaskChecklistCard(state: BiliUiState) {
    val reward = state.accountStatus?.takeIf { it.isLogin }?.reward
    val targetCoins = state.config.targetCoins
    val coined = reward?.coinsTossedToday ?: 0

    FrostedCard(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("今日 4 项任务进度", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = NeonColors.Ink)
            TaskRow(
                title = "每日登录",
                desc = "触发主页与账号活跃接口 (+5 EXP)",
                done = reward?.login == true,
                statusText = if (reward?.login == true) "已入账 +5" else "待完成"
            )
            TaskRow(
                title = "观看视频",
                desc = "上报播放心跳，失败自动回退历史接口 (+5 EXP)",
                done = reward?.watch == true,
                statusText = when {
                    reward?.watch == true -> "已入账 +5"
                    !state.config.enableWatch -> "已关闭"
                    else -> "待完成"
                }
            )
            TaskRow(
                title = "每日投币",
                desc = "每币 +10 EXP，跳过本人稿件 · 转载最多 1 币",
                done = targetCoins > 0 && coined >= targetCoins,
                statusText = if (targetCoins == 0) "已设为 0 币" else "$coined / $targetCoins 枚 (+${coined * 10})"
            )
            TaskRow(
                title = "分享视频",
                desc = "提交 Web 分享并核验入账（部分账号受 B 站风控限制）",
                done = reward?.share == true,
                statusText = when {
                    reward?.share == true -> "已入账 +5"
                    !state.config.enableShare -> "已关闭"
                    else -> "待完成"
                }
            )
        }
    }
}

@Composable
private fun TaskRow(title: String, desc: String, done: Boolean, statusText: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(NeonColors.SurfaceAlt)
            .border(1.dp, NeonColors.Border, RoundedCornerShape(10.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = NeonColors.Ink)
            Text(desc, fontSize = 11.sp, color = NeonColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Spacer(modifier = Modifier.width(8.dp))
        BiliPillTag(
            text = statusText,
            fg = if (done) NeonColors.Emerald else NeonColors.Muted,
            bg = if (done) NeonColors.EmeraldTint else NeonColors.SegmentTrack,
            border = if (done) NeonColors.EmeraldBorder else NeonColors.Border
        )
    }
}

@Composable
private fun BiliLiveLogCard(logs: List<BiliStepLog>) {
    FrostedCard(shape = RoundedCornerShape(14.dp)) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("本次执行明细", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = NeonColors.Ink)
            for (item in logs.takeLast(16)) {
                val color = when (item.level) {
                    "success" -> NeonColors.Emerald
                    "warn" -> NeonColors.Amber
                    "error" -> NeonColors.Rose
                    else -> NeonColors.InkSoft
                }
                Text(
                    text = "[${item.time}] ${item.message}",
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp,
                    color = color
                )
            }
        }
    }
}

@Composable
private fun BiliStatusFooter(state: BiliUiState) {
    val dotColor = when (state.statusTone) {
        BiliStatusTone.READY, BiliStatusTone.SUCCESS -> NeonColors.Emerald
        BiliStatusTone.BUSY -> BiliPink
        BiliStatusTone.WARN -> NeonColors.Amber
        BiliStatusTone.ERROR -> NeonColors.Rose
    }
    FrostedBar {
        Column {
            HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(dotColor))
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.statusText,
                    fontSize = 12.sp,
                    color = NeonColors.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun BiliPillTag(text: String, fg: Color, bg: Color, border: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(text = text, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun BiliManualCookieDialog(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        title = { Text("手动粘贴 B 站 Cookie", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NeonColors.Ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "粘贴完整 B 站 Cookie 字符串（需包含 SESSDATA=...; bili_jct=...），程序会自动解析并加密存储在本机。",
                    fontSize = 12.sp,
                    color = NeonColors.Muted
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("SESSDATA=...; bili_jct=...;", fontSize = 12.5.sp, color = NeonColors.Faint) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NeonColors.Ink,
                        unfocusedTextColor = NeonColors.Ink,
                        focusedBorderColor = BiliPink,
                        unfocusedBorderColor = NeonColors.Border
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(input) },
                enabled = input.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = BiliPink, contentColor = Color.White)
            ) { Text("验证并保存") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BiliScheduleDialog(
    enabled: Boolean,
    hour: Int,
    minute: Int,
    onSave: (Boolean, Int, Int) -> Unit,
    onDismiss: () -> Unit
) {
    var en by remember { mutableStateOf(enabled) }
    var h by remember { mutableIntStateOf(hour) }
    var m by remember { mutableIntStateOf(minute) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        title = { Text("B 站每日定时领经验", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NeonColors.Ink) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("开启每日自动领经验", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = NeonColors.Ink)
                    Switch(
                        checked = en,
                        onCheckedChange = { en = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = BiliPink)
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("小时", fontSize = 11.5.sp, color = NeonColors.Muted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { h = (h + 23) % 24 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("-") }
                            Text(String.format("%02d", h), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = NeonColors.Ink, modifier = Modifier.padding(horizontal = 10.dp))
                            OutlinedButton(onClick = { h = (h + 1) % 24 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("+") }
                        }
                    }
                    Text(":", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = NeonColors.Ink)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("分钟", fontSize = 11.5.sp, color = NeonColors.Muted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { m = (m + 55) % 60 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("-") }
                            Text(String.format("%02d", m), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = NeonColors.Ink, modifier = Modifier.padding(horizontal = 10.dp))
                            OutlinedButton(onClick = { m = (m + 5) % 60 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("+") }
                        }
                    }
                }
                Text(
                    text = "提示：定时任务基于 Android WorkManager，将按您当前设置的「每日投币数 / 保留底线」自动执行全部已保存的 B 站账号。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = NeonColors.Muted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(en, h, m) },
                colors = ButtonDefaults.buttonColors(containerColor = BiliPink, contentColor = Color.White)
            ) { Text("保存设置") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun BiliHistoryLogsDialog(logs: List<BiliRunRecord>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        title = { Text("最近 B 站执行记录 (${logs.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NeonColors.Ink) },
        text = {
            if (logs.isEmpty()) {
                Text("暂无执行记录，完成一次一键获取经验后会在这里显示。", fontSize = 13.sp, color = NeonColors.Muted)
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (item in logs) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = NeonColors.SurfaceAlt,
                            border = BorderStroke(1.dp, NeonColors.Border)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text("${item.accountName} (Lv.${item.level})", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = NeonColors.Ink)
                                    Text(item.source, fontSize = 11.sp, color = BiliPink)
                                }
                                Text(item.timestamp, fontSize = 11.sp, color = NeonColors.Faint)
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(text = item.summary, fontSize = 12.sp, color = NeonColors.InkSoft)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = BiliPink, contentColor = Color.White)
            ) { Text("关闭") }
        }
    )
}

@Composable
private fun BiliPrivacyNoticeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        title = { Text("B 站功能安全与合规声明", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = NeonColors.Ink) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "1. 凭证本地加密与直连\n您的 B 站 SESSDATA / bili_jct 凭证经 Android Keystore (AES-256-GCM) 加密保存在本机私有目录（已禁用云备份），不经过任何第三方服务器，仅直连 B 站官方域名（api.bilibili.com / www.bilibili.com）。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = NeonColors.InkSoft
                )
                Text(
                    text = "2. Root 手机隐私泄露风险警示\nSESSDATA 等价于 B 站登录态凭证。在已 Root、解锁特权或装有不可信系统级模块的手机上，具备 Root 权限的程序仍可能绕过沙盒读取数据目录或内存。请勿在已 Root 手机长期保存登录凭证，或用完及时移除。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = NeonColors.Rose
                )
                Text(
                    text = "3. 免费开源与合规说明\n本软件完全免费开源（https://github.com/ctxha/tieba-neoncat-toolbox），仅限本人自有账号日常升级辅助，严禁倒卖及任何违法用途。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = NeonColors.InkSoft
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = BiliPink, contentColor = Color.White)
            ) { Text("同意并继续") }
        }
    )
}
