package com.tiebatoolbox.android.sign.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.sign.core.FollowedForum
import com.tiebatoolbox.android.sign.core.ForumSignStatus
import com.tiebatoolbox.android.sign.core.SignRunRecord
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.sign.ui.ForumFilter
import com.tiebatoolbox.android.sign.ui.SignColors
import com.tiebatoolbox.android.sign.ui.SignNeonTheme
import com.tiebatoolbox.android.sign.ui.SignUiState
import com.tiebatoolbox.android.sign.ui.SignViewModel
import com.tiebatoolbox.android.sign.ui.StatusTone
import com.tiebatoolbox.android.sign.ui.WebLoginDialog
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard

@Composable
fun TiebaAutoSignApp(
    vm: SignViewModel = viewModel(),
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
    var pendingDeleteAccount by remember { mutableStateOf<TiebaAccount?>(null) }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional notification permission */ }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            SignHeaderBar(
                scheduleEnabled = state.scheduleEnabled,
                onOpenTheme = onOpenThemeSettings,
                onShowNotice = { showNoticeDialog = true },
                onShowSchedule = { showScheduleDialog = true },
                onShowLogs = { showLogsDialog = true }
            )
        },
        bottomBar = {
            SignStatusFooter(state = state)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "account-card") {
                AccountCard(
                    state = state,
                    onSelectAccount = vm::selectAccount,
                    onWebLogin = { showWebLogin = true },
                    onManualLogin = { showManualDialog = true },
                    onRequestDelete = { pendingDeleteAccount = it }
                )
            }

            item(key = "action-card") {
                CheckInActionCard(
                    state = state,
                    onSignCurrent = { vm.signCurrentAccount(onlyFailed = false) },
                    onRetryFailed = { vm.signCurrentAccount(onlyFailed = true) },
                    onSignAllAccounts = vm::signAllAccounts,
                    onRefresh = vm::refreshForums,
                    onStop = vm::stopTask
                )
            }

            item(key = "kpi-row") {
                SignKpiGrid(state = state)
            }

            item(key = "filter-card") {
                ForumFilterCard(
                    state = state,
                    onFilterChange = vm::setFilter,
                    onSearchChange = vm::setSearchQuery
                )
            }

            val visible = state.visibleForums
            if (visible.isEmpty()) {
                item(key = "empty-card") {
                    SignEmptyCard(hasAccount = state.activeAccount != null, hasForums = state.forums.isNotEmpty())
                }
            } else {
                items(visible, key = { "forum:${it.name}" }) { forum ->
                    ForumSignRowCard(
                        forum = forum,
                        isBusy = state.isBusy,
                        onTapSign = { vm.signSingleForum(forum.name) }
                    )
                }
            }

            item(key = "bottom-spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showWebLogin) {
        WebLoginDialog(
            onCredentialsCaptured = { bduss, stoken ->
                showWebLogin = false
                vm.addOrUpdateAccount(bduss, stoken) { _, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onDismiss = { showWebLogin = false }
        )
    }

    if (showManualDialog) {
        ManualCredentialDialog(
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
        ScheduleDialog(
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
                    if (en) String.format("已开启每日 %02d:%02d 自动签到", h, m) else "已关闭每日定时签到",
                    Toast.LENGTH_SHORT
                ).show()
            },
            onDismiss = { showScheduleDialog = false }
        )
    }

    if (showLogsDialog) {
        LogsDialog(
            logs = state.logs,
            onDismiss = { showLogsDialog = false }
        )
    }

    if (showNoticeDialog) {
        PrivacyNoticeDialog(
            onDismiss = {
                vm.markNoticeSeen()
                showNoticeDialog = false
            }
        )
    }

    val delTarget = pendingDeleteAccount
    if (delTarget != null) {
        AlertDialog(
            onDismissRequest = { pendingDeleteAccount = null },
            containerColor = SignColors.SurfaceSolid,
            title = { Text("移除本地账号", fontWeight = FontWeight.Bold) },
            text = { Text("确定要从本机移除「${delTarget.displayName}」的登录凭证吗？（不会影响百度账号本身）") },
            confirmButton = {
                Button(
                    onClick = {
                        vm.removeAccount(delTarget.id)
                        pendingDeleteAccount = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = SignColors.Rose)
                ) {
                    Text("确认移除")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteAccount = null }) {
                    Text("取消")
                }
            }
        )
    }
}

@Composable
private fun SignHeaderBar(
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
                NeonSignMark(modifier = Modifier.size(34.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "贴吧一键签到",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = SignColors.Ink,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        SignPillTag(
                            text = "氖猫版",
                            fg = SignColors.EmeraldDark,
                            bg = SignColors.EmeraldTint,
                            border = SignColors.EmeraldBorder
                        )
                    }
                    Text(
                        text = "二合一工具箱 · 纯本地直连 · 客户端满经验",
                        fontSize = 11.sp,
                        color = SignColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onOpenTheme, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Palette, contentDescription = "主题与磨砂设置", tint = SignColors.Indigo, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onShowNotice, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.Campaign, contentDescription = "隐私与开源声明", tint = SignColors.Emerald, modifier = Modifier.size(19.dp))
                }
                IconButton(onClick = onShowSchedule, modifier = Modifier.size(32.dp)) {
                    Icon(
                        Icons.Rounded.Schedule,
                        contentDescription = "定时自动签到",
                        tint = if (scheduleEnabled) SignColors.Emerald else SignColors.InkSoft,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onShowLogs, modifier = Modifier.size(32.dp)) {
                    Icon(Icons.Rounded.History, contentDescription = "签到记录", tint = SignColors.InkSoft, modifier = Modifier.size(19.dp))
                }
            }
            HorizontalDivider(color = SignColors.Border, thickness = 1.dp)
        }
    }
}

@Composable
private fun NeonSignMark(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(SignColors.Emerald, SignColors.EmeraldCyan),
                start = Offset.Zero,
                end = Offset(w, h)
            ),
            cornerRadius = CornerRadius(w * 0.26f, h * 0.26f)
        )
        val head = Path().apply {
            moveTo(w * 0.25f, h * 0.44f)
            lineTo(w * 0.27f, h * 0.23f)
            lineTo(w * 0.42f, h * 0.34f)
            lineTo(w * 0.58f, h * 0.34f)
            lineTo(w * 0.73f, h * 0.23f)
            lineTo(w * 0.75f, h * 0.44f)
            lineTo(w * 0.78f, h * 0.62f)
            lineTo(w * 0.66f, h * 0.76f)
            lineTo(w * 0.50f, h * 0.79f)
            lineTo(w * 0.34f, h * 0.76f)
            lineTo(w * 0.22f, h * 0.62f)
            close()
        }
        drawPath(head, color = Color(0xF5FFFFFF))
        val eyeR = w * 0.056f
        drawCircle(SignColors.Emerald, radius = eyeR, center = Offset(w * 0.37f, h * 0.53f))
        drawCircle(SignColors.Emerald, radius = eyeR, center = Offset(w * 0.63f, h * 0.53f))
        val check = Path().apply {
            moveTo(w * 0.41f, h * 0.65f)
            lineTo(w * 0.48f, h * 0.71f)
            lineTo(w * 0.61f, h * 0.59f)
        }
        drawPath(
            path = check,
            color = SignColors.EmeraldDark,
            style = Stroke(width = w * 0.065f, cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
private fun AccountCard(
    state: SignUiState,
    onSelectAccount: (String) -> Unit,
    onWebLogin: () -> Unit,
    onManualLogin: () -> Unit,
    onRequestDelete: (TiebaAccount) -> Unit
) {
    FrostedCard(
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("贴吧账号", fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, color = SignColors.Ink)
                if (state.scheduleEnabled) {
                    SignPillTag(
                        text = String.format("每日 %02d:%02d 自动签", state.scheduleHour, state.scheduleMinute),
                        fg = SignColors.EmeraldDark,
                        bg = SignColors.EmeraldTint,
                        border = SignColors.EmeraldBorder
                    )
                }
            }

            val active = state.activeAccount
            if (active != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = SignColors.SurfaceAlt,
                    border = BorderStroke(1.dp, SignColors.Border)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = active.displayName,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = SignColors.Ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = if (active.lastSignSummary.isNotBlank()) {
                                    "上次：${active.lastSignSummary}"
                                } else {
                                    "凭证：${active.maskedBduss}"
                                },
                                fontSize = 11.5.sp,
                                color = SignColors.Muted,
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
                                tint = if (!state.isBusy) SignColors.Muted else SignColors.Faint,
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
                                label = { Text(acc.displayName, fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = SignColors.EmeraldTint,
                                    selectedLabelColor = SignColors.EmeraldDark
                                )
                            )
                        }
                    }
                }
            } else {
                Text(
                    text = "尚未添加百度贴吧账号。凭证经 Android Keystore 加密保存在本机私有空间，仅直连百度贴吧官方接口。安全提示：已 Root 手机存在登录凭证被恶意特权程序窃取的风险，请勿在已 Root 设备上长期保存 BDUSS。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = SignColors.Muted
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
                    Icon(Icons.Rounded.Language, contentDescription = null, modifier = Modifier.size(16.dp), tint = SignColors.Emerald)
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
                    Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp), tint = SignColors.Indigo)
                    Spacer(modifier = Modifier.width(5.dp))
                    Text("粘贴 BDUSS", fontSize = 12.5.sp, maxLines = 1, softWrap = false)
                }
            }
        }
    }
}

@Composable
private fun CheckInActionCard(
    state: SignUiState,
    onSignCurrent: () -> Unit,
    onRetryFailed: () -> Unit,
    onSignAllAccounts: () -> Unit,
    onRefresh: () -> Unit,
    onStop: () -> Unit
) {
    FrostedCard(
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!state.isBusy) {
                    Button(
                        onClick = onSignCurrent,
                        enabled = state.activeAccount != null,
                        shape = RoundedCornerShape(11.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("一键签到全部贴吧", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = onRefresh,
                        enabled = state.activeAccount != null,
                        shape = RoundedCornerShape(11.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = "刷新", modifier = Modifier.size(18.dp))
                    }
                } else {
                    OutlinedButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(11.dp),
                        border = BorderStroke(1.dp, SignColors.RoseBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = SignColors.RoseTint,
                            contentColor = SignColors.Rose
                        ),
                        contentPadding = PaddingValues(vertical = 12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("停止签到", fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (!state.isBusy && (state.failedCount > 0 || state.accounts.size > 1)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (state.failedCount > 0) {
                        OutlinedButton(
                            onClick = onRetryFailed,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, SignColors.AmberBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SignColors.AmberTint,
                                contentColor = SignColors.Amber
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Text("重试失败吧 (${state.failedCount})", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    if (state.accounts.size > 1) {
                        OutlinedButton(
                            onClick = onSignAllAccounts,
                            shape = RoundedCornerShape(9.dp),
                            border = BorderStroke(1.dp, SignColors.EmeraldBorder),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = SignColors.EmeraldTint,
                                contentColor = SignColors.EmeraldDark
                            ),
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("全部 ${state.accounts.size} 账号一键签", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            AnimatedVisibility(visible = state.isBusy) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (state.progressTotal > 0) {
                        LinearProgressIndicator(
                            progress = { state.progressFraction },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = SignColors.Emerald,
                            trackColor = SignColors.EmeraldTint
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape),
                            color = SignColors.Emerald,
                            trackColor = SignColors.EmeraldTint
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SignKpiGrid(state: SignUiState) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SignKpiCard("关注贴吧", state.totalCount.toString(), SignColors.Indigo, SignColors.Ink, modifier = Modifier.weight(1f))
        SignKpiCard("已签到", state.doneCount.toString(), SignColors.Emerald, SignColors.Emerald, badge = state.doneRateText, modifier = Modifier.weight(1f))
        SignKpiCard("待签到", state.pendingCount.toString(), SignColors.EmeraldCyan, if (state.pendingCount > 0) SignColors.Indigo else SignColors.Faint, modifier = Modifier.weight(1f))
        SignKpiCard("本次经验", "+${state.todayBonusExp}", SignColors.Amber, if (state.todayBonusExp > 0) SignColors.Amber else SignColors.Faint, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun SignKpiCard(
    label: String,
    value: String,
    accent: Color,
    valueColor: Color,
    badge: String = "",
    modifier: Modifier = Modifier
) {
    FrostedCard(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp)
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .background(accent)
            )
            Column(modifier = Modifier.padding(horizontal = 9.dp, vertical = 9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(label, fontSize = 11.sp, color = SignColors.Muted, maxLines = 1)
                    if (badge.isNotEmpty()) {
                        Text(badge, fontSize = 10.sp, fontWeight = FontWeight.Bold, color = SignColors.Emerald)
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(value, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = valueColor, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ForumFilterCard(
    state: SignUiState,
    onFilterChange: (ForumFilter) -> Unit,
    onSearchChange: (String) -> Unit
) {
    FrostedCard(
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                item {
                    FilterChip(
                        selected = state.filter == ForumFilter.ALL,
                        onClick = { onFilterChange(ForumFilter.ALL) },
                        label = { Text("全部 (${state.totalCount})", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            labelColor = SignColors.InkSoft,
                            selectedContainerColor = SignColors.EmeraldTint,
                            selectedLabelColor = SignColors.EmeraldDark
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == ForumFilter.PENDING,
                        onClick = { onFilterChange(ForumFilter.PENDING) },
                        label = { Text("待签 (${state.pendingCount})", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            labelColor = SignColors.InkSoft,
                            selectedContainerColor = SignColors.IndigoTint,
                            selectedLabelColor = SignColors.Indigo
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == ForumFilter.DONE,
                        onClick = { onFilterChange(ForumFilter.DONE) },
                        label = { Text("已签 (${state.doneCount})", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            labelColor = SignColors.InkSoft,
                            selectedContainerColor = SignColors.EmeraldTint,
                            selectedLabelColor = SignColors.EmeraldDark
                        )
                    )
                }
                item {
                    FilterChip(
                        selected = state.filter == ForumFilter.FAILED,
                        onClick = { onFilterChange(ForumFilter.FAILED) },
                        label = { Text("失败/跳过 (${state.failedOrSkippedCount})", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(
                            containerColor = Color.Transparent,
                            labelColor = SignColors.InkSoft,
                            selectedContainerColor = SignColors.AmberTint,
                            selectedLabelColor = SignColors.Amber
                        )
                    )
                }
            }

            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = SignColors.Muted, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除", tint = SignColors.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                placeholder = { Text("搜索贴吧名称", fontSize = 13.sp, color = SignColors.Faint) },
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = SignColors.Ink,
                    unfocusedTextColor = SignColors.Ink,
                    cursorColor = SignColors.Emerald,
                    focusedBorderColor = SignColors.Emerald,
                    unfocusedBorderColor = SignColors.Border,
                    focusedContainerColor = SignColors.SurfaceAlt,
                    unfocusedContainerColor = SignColors.SurfaceAlt
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun ForumSignRowCard(
    forum: FollowedForum,
    isBusy: Boolean,
    onTapSign: () -> Unit
) {
    val (pillText, fg, bg, border) = when (forum.status) {
        ForumSignStatus.SIGNED -> Quad(
            if (forum.bonusExp > 0) "+${forum.bonusExp} 经验" else "已签到",
            SignColors.EmeraldDark, SignColors.EmeraldTint, SignColors.EmeraldBorder
        )
        ForumSignStatus.ALREADY_SIGNED -> Quad(
            "今日已签",
            SignColors.EmeraldDark, SignColors.EmeraldTint, SignColors.EmeraldBorder
        )
        ForumSignStatus.SIGNING -> Quad(
            "签到中…",
            SignColors.Indigo, SignColors.IndigoTint, SignColors.IndigoBorder
        )
        ForumSignStatus.SKIPPED -> Quad(
            "已跳过",
            SignColors.Amber, SignColors.AmberTint, SignColors.AmberBorder
        )
        ForumSignStatus.FAILED -> Quad(
            "失败 · 点此重试",
            SignColors.Rose, SignColors.RoseTint, SignColors.RoseBorder
        )
        ForumSignStatus.PENDING -> Quad(
            "待签 · 点此单签",
            SignColors.Muted, SignColors.SurfaceAlt, SignColors.Border
        )
    }

    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isBusy && !forum.isDone, onClick = onTapSign),
        shape = RoundedCornerShape(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "${forum.name}吧",
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = SignColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (forum.level > 0) {
                        SignPillTag(
                            text = "Lv.${forum.level}",
                            fg = SignColors.Indigo,
                            bg = SignColors.IndigoTint,
                            border = SignColors.IndigoBorder
                        )
                    }
                }
                if (forum.message.isNotBlank()) {
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = forum.message,
                        fontSize = 11.5.sp,
                        color = SignColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(modifier = Modifier.width(8.dp))
            SignPillTag(text = pillText, fg = fg, bg = bg, border = border)
        }
    }
}

private data class Quad(val text: String, val fg: Color, val bg: Color, val border: Color)

@Composable
private fun SignEmptyCard(hasAccount: Boolean, hasForums: Boolean) {
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 38.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = when {
                    !hasAccount -> "请先登录百度贴吧账号"
                    !hasForums -> "点击「一键签到」或右上角刷新按钮"
                    else -> "当前筛选条件下没有贴吧"
                },
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = SignColors.InkSoft
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = when {
                    !hasAccount -> "支持内置网页登录自动获取凭证，或直接粘贴 BDUSS"
                    !hasForums -> "将自动拉取您关注的全部贴吧并逐个执行客户端满经验签到"
                    else -> "试试切换到「全部」标签或清空搜索关键词"
                },
                fontSize = 12.sp,
                color = SignColors.Muted
            )
        }
    }
}

@Composable
private fun SignStatusFooter(state: SignUiState) {
    val dotColor = when (state.statusTone) {
        StatusTone.READY, StatusTone.SUCCESS -> SignColors.Emerald
        StatusTone.BUSY -> SignColors.Indigo
        StatusTone.WARN -> SignColors.Amber
        StatusTone.ERROR -> SignColors.Rose
    }
    FrostedBar {
        Column {
            HorizontalDivider(color = SignColors.Border, thickness = 1.dp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = state.statusText,
                    fontSize = 12.sp,
                    color = SignColors.InkSoft,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun SignPillTag(text: String, fg: Color, bg: Color, border: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = text,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun ManualCredentialDialog(
    onSubmit: (String) -> Unit,
    onDismiss: () -> Unit
) {
    var input by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SignColors.SurfaceSolid,
        title = { Text("手动粘贴 BDUSS / Cookie", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "直接粘贴纯 BDUSS 值，或浏览器复制的完整 Cookie 字符串（含 BDUSS=...; STOKEN=...），程序会自动提取。",
                    fontSize = 12.sp,
                    color = SignColors.Muted
                )
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text("粘贴 BDUSS 或完整 Cookie…", fontSize = 12.5.sp) },
                    minLines = 3,
                    maxLines = 5,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(input) },
                enabled = input.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald)
            ) {
                Text("验证并保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun ScheduleDialog(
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
        containerColor = SignColors.SurfaceSolid,
        title = { Text("每日定时后台签到", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("开启每日自动签到", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Switch(
                        checked = en,
                        onCheckedChange = { en = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = SignColors.Emerald)
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("小时", fontSize = 11.5.sp, color = SignColors.Muted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { h = (h + 23) % 24 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("-") }
                            Text(String.format("%02d", h), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
                            OutlinedButton(onClick = { h = (h + 1) % 24 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("+") }
                        }
                    }
                    Text(":", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("分钟", fontSize = 11.5.sp, color = SignColors.Muted)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedButton(onClick = { m = (m + 55) % 60 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("-") }
                            Text(String.format("%02d", m), fontSize = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 10.dp))
                            OutlinedButton(onClick = { m = (m + 5) % 60 }, contentPadding = PaddingValues(0.dp), modifier = Modifier.size(34.dp)) { Text("+") }
                        }
                    }
                }

                Text(
                    text = "提示：定时任务基于 Android WorkManager，联网时会在设定时间附近自动签到全部已保存账号。国产系统建议在电池设置中允许本应用后台运行以提升准时率。",
                    fontSize = 11.5.sp,
                    lineHeight = 17.sp,
                    color = SignColors.Muted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onSave(en, h, m) },
                colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald)
            ) {
                Text("保存设置")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        }
    )
}

@Composable
private fun LogsDialog(
    logs: List<SignRunRecord>,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SignColors.SurfaceSolid,
        title = { Text("最近签到记录 (${logs.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            if (logs.isEmpty()) {
                Text("暂无签到记录，完成一次一键签到后会在这里显示。", fontSize = 13.sp, color = SignColors.Muted)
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
                            color = SignColors.SurfaceAlt,
                            border = BorderStroke(1.dp, SignColors.Border)
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(item.accountName, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = SignColors.Ink)
                                    Text(item.source, fontSize = 11.sp, color = SignColors.EmeraldDark)
                                }
                                Text(item.timestamp, fontSize = 11.sp, color = SignColors.Faint)
                                Spacer(modifier = Modifier.height(3.dp))
                                Text(
                                    text = "共 ${item.total} 吧 · 新签 ${item.signedNow} · 原已签 ${item.alreadySigned} · 失败 ${item.failed} · +${item.totalBonusExp} 经验",
                                    fontSize = 12.sp,
                                    color = SignColors.InkSoft
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald)
            ) {
                Text("关闭")
            }
        }
    )
}

@Composable
private fun PrivacyNoticeDialog(onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SignColors.SurfaceSolid,
        title = { Text("免费开源与隐私安全声明", fontWeight = FontWeight.Bold, fontSize = 16.sp) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "1. 完全免费开源 · 谨防倒卖受骗\n本软件「贴吧氖猫工具箱（回复查询 + 一键签到）」为完全免费的开源工具，官方开源地址：https://github.com/ctxha/tieba-neoncat-toolbox。绝不以任何形式收费，如花钱购买请立即退款举报。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = SignColors.InkSoft
                )
                Text(
                    text = "2. 凭证加密与纯本地直连\n您的百度 BDUSS / STOKEN 凭证经 Android Keystore（AES-256-GCM）加密后保存在本机应用私有目录（已禁用云备份），不经过任何第三方服务器，仅直连百度贴吧官方域名（tieba.baidu.com / tiebac.baidu.com）。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = SignColors.InkSoft
                )
                Text(
                    text = "3. Root 手机隐私泄露风险警示\nBDUSS 等价于百度账号登录会话凭证。在已 Root、解锁特权或装有不可信系统级模块的手机上，具备 Root 权限的恶意程序仍可能绕过沙盒、读取数据目录或 Hook 内存窃取凭证，导致隐私与账号泄露。请勿在已 Root 手机上登录保存 BDUSS，或用完后及时删除本地账号。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = SignColors.Rose
                )
                Text(
                    text = "4. 合规使用与严禁违法行为\n请仅用于本人自有贴吧账号日常签到与个人公开数据备份学习；严禁用于人肉搜索、“开盒”、网络暴力、骚扰他人或任何违法及商业用途。",
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    color = SignColors.InkSoft
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = SignColors.Emerald)
            ) {
                Text("同意并继续")
            }
        }
    )
}
