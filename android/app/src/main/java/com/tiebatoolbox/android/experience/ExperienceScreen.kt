package com.tiebatoolbox.android.experience

import android.content.ActivityNotFoundException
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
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
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard
import java.text.DateFormat
import java.util.Date

@Composable
fun ExperienceScreen(
    account: TiebaAccount?,
    vm: ExperienceViewModel = viewModel(),
    onOpenThemeSettings: () -> Unit = {},
    onGoToSign: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsState()
    val context = LocalContext.current
    var showResetConfirm by remember { mutableStateOf(false) }

    LaunchedEffect(account?.id, account?.bduss) {
        vm.syncAccount(account)
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            ExperienceHeaderBar(onOpenTheme = onOpenThemeSettings)
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item(key = "exp-account") {
                ExperienceAccountCard(
                    account = account,
                    verifiedName = state.verifiedName,
                    uid = state.uid,
                    onGoToSign = onGoToSign
                )
            }

            item(key = "exp-input") {
                ExperienceInputCard(
                    state = state,
                    accountBound = account != null,
                    onInputChange = vm::updateInput,
                    onIntervalChange = vm::updateInterval,
                    onPreview = { vm.loadTarget(account) }
                )
            }

            state.target?.let { target ->
                item(key = "exp-target") {
                    ExperienceTargetCard(
                        target = target,
                        state = state,
                        onOpenPost = { pid -> openTiebaThread(context, target.tid, pid) },
                        onAllowedChange = vm::setAllowed,
                        onRecoveryLinkChange = vm::updateRecoveryLink,
                        onReconcile = vm::reconcile,
                        onStartOrContinue = { vm.startOrContinue(account) },
                        onStop = vm::stopRunning,
                        onRequestReset = { showResetConfirm = true }
                    )
                }
            }

            if (state.isBusy || state.statusText.isNotEmpty()) {
                item(key = "exp-status") {
                    ExperienceStatusCard(state = state)
                }
            }

            item(key = "exp-bottom-spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showResetConfirm) {
        AlertDialog(
            onDismissRequest = { showResetConfirm = false },
            containerColor = NeonColors.SurfaceSolid,
            title = { Text("重置本帖进度", fontWeight = FontWeight.Bold, color = NeonColors.Ink) },
            text = {
                Text(
                    "确定要清除本账号在该帖的本地进度记录吗？（仅清除本地断点，不会删除已发出的贴吧回复；若楼层已被吞或跨天未完成，重置后可重新开始）",
                    color = NeonColors.InkSoft,
                    fontSize = 13.sp,
                    lineHeight = 19.sp
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showResetConfirm = false
                        vm.resetProgress()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Rose)
                ) { Text("确认重置") }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirm = false }) {
                    Text("取消", color = NeonColors.Muted)
                }
            }
        )
    }
}

@Composable
private fun ExperienceHeaderBar(onOpenTheme: () -> Unit) {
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
                    color = NeonColors.AmberTint,
                    border = BorderStroke(1.dp, NeonColors.AmberBorder),
                    modifier = Modifier.size(34.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Forum,
                            contentDescription = null,
                            tint = NeonColors.Amber,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "贴吧水帖经验",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = NeonColors.AmberTint,
                            border = BorderStroke(1.dp, NeonColors.AmberBorder)
                        ) {
                            Text(
                                text = "1+3+赞",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NeonColors.Amber,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "吧务指定经验帖 · 1 条新楼层 + 3 条楼中楼 + 点赞本人楼层",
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
private fun ExperienceAccountCard(
    account: TiebaAccount?,
    verifiedName: String,
    uid: Long,
    onGoToSign: () -> Unit
) {
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (account != null) NeonColors.Emerald else NeonColors.Amber)
            )
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (account != null) {
                        "当前绑定账号 · ${verifiedName.ifBlank { account.displayName }}"
                    } else {
                        "尚未绑定贴吧账号"
                    },
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NeonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = when {
                        account == null -> "复用「贴吧签到」的本地账号凭证，请先前往绑定"
                        uid > 0L -> "已校验会话 · UID $uid"
                        else -> "复用「贴吧签到」当前选中的账号，预览帖子时自动核验会话"
                    },
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted
                )
            }
            if (account == null) {
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onGoToSign,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    border = BorderStroke(1.dp, NeonColors.BrandBorder)
                ) {
                    Text("去绑定", fontSize = 12.sp, color = NeonColors.BrandText)
                }
            }
        }
    }
}

@Composable
private fun ExperienceInputCard(
    state: ExperienceUiState,
    accountBound: Boolean,
    onInputChange: (String) -> Unit,
    onIntervalChange: (String) -> Unit,
    onPreview: () -> Unit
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
            Text(
                text = "目标帖子与间隔设置",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = NeonColors.Ink
            )

            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                enabled = !state.isBusy,
                label = { Text("吧务指定的帖子链接或分享文案", fontSize = 12.5.sp) },
                placeholder = { Text("如 https://tieba.baidu.com/p/123456", fontSize = 12.5.sp) },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
                shape = RoundedCornerShape(12.dp),
                colors = expTextFieldColors()
            )

            if (state.input.isNotBlank() && state.parsedTid == null) {
                Text(
                    text = "未识别到有效的贴吧帖子链接（支持 tieba.baidu.com/p/...、jump2.bdimg.com/p/... 等）。",
                    fontSize = 11.5.sp,
                    color = NeonColors.Rose
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = state.interval,
                    onValueChange = onIntervalChange,
                    enabled = !state.isBusy,
                    singleLine = true,
                    label = { Text("回复间隔（秒）", fontSize = 12.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(136.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = expTextFieldColors()
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("快捷间隔（防频控建议 ≥15 秒）", fontSize = 11.sp, color = NeonColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        for (sec in listOf(10, 15, 20, 30)) {
                            val selected = state.interval == sec.toString()
                            FilterChip(
                                selected = selected,
                                enabled = !state.isBusy,
                                onClick = { onIntervalChange(sec.toString()) },
                                label = { Text("${sec}s", fontSize = 11.5.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = NeonColors.AmberTint,
                                    selectedLabelColor = NeonColors.Amber,
                                    labelColor = NeonColors.InkSoft
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = !state.isBusy,
                                    selected = selected,
                                    borderColor = NeonColors.Border,
                                    selectedBorderColor = NeonColors.AmberBorder
                                )
                            )
                        }
                    }
                }
            }

            if (state.interval.isNotBlank() && state.parsedInterval == null) {
                Text(
                    text = "回复间隔需在 1 至 3600 秒之间。",
                    fontSize = 11.5.sp,
                    color = NeonColors.Rose
                )
            }

            Button(
                onClick = onPreview,
                enabled = !state.isBusy && accountBound && state.parsedTid != null,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = NeonColors.Brand,
                    contentColor = Color.White
                )
            ) {
                Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("解析并预览帖子", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ExperienceTargetCard(
    target: Target,
    state: ExperienceUiState,
    onOpenPost: (Long) -> Unit,
    onAllowedChange: (Boolean) -> Unit,
    onRecoveryLinkChange: (String) -> Unit,
    onReconcile: (Boolean) -> Unit,
    onStartOrContinue: () -> Unit,
    onStop: () -> Unit,
    onRequestReset: () -> Unit
) {
    val rec = state.record
    val step = state.step
    val completed = state.completed
    val hasProgress = completed > 0 || step != Step.READY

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
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = target.title.ifBlank { "帖子 ${target.tid}" },
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonColors.Ink,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${target.forum}吧 · 帖号 ${target.tid} · 账号 ${state.verifiedName}（UID ${state.uid}）",
                        fontSize = 11.5.sp,
                        color = NeonColors.Muted
                    )
                }
                if (hasProgress && !state.isBusy) {
                    IconButton(onClick = onRequestReset) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteSweep,
                            contentDescription = "重置本帖进度",
                            tint = NeonColors.Rose
                        )
                    }
                }
            }

            // Progress summary
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = NeonColors.SurfaceAlt,
                border = BorderStroke(1.dp, NeonColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "本轮进度：回复 $completed / $REPLY_COUNT · 点赞 ${if (step == Step.FINISHED) "1 / 1" else "0 / 1"}",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NeonColors.Ink
                        )
                        val badgeLabel = when (step) {
                            Step.FINISHED -> "今日已完成"
                            Step.REPLIED -> "待点赞"
                            Step.REPLY_PENDING -> "回复待核对"
                            Step.LIKE_PENDING -> "点赞待核对"
                            Step.READY -> if (completed > 0) "待继续" else "就绪"
                        }
                        val badgeColor = when (step) {
                            Step.FINISHED -> NeonColors.Emerald
                            Step.REPLY_PENDING, Step.LIKE_PENDING -> NeonColors.Rose
                            else -> NeonColors.Amber
                        }
                        Text(
                            text = badgeLabel,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = badgeColor
                        )
                    }
                    val totalSteps = REPLY_COUNT + 1
                    val doneSteps = completed + if (step == Step.FINISHED) 1 else 0
                    LinearProgressIndicator(
                        progress = { doneSteps.toFloat() / totalSteps.toFloat() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = if (step == Step.FINISHED) NeonColors.Emerald else NeonColors.Amber,
                        trackColor = NeonColors.SegmentTrack
                    )
                    Text(
                        text = "执行规则：先在此帖发 1 条「3」，再在本人新楼层下回复 3 条「3」，完成后给本人刚发的新楼层点赞 1 次（跨天 00:00 自动重置）。",
                        fontSize = 11.5.sp,
                        color = NeonColors.Muted,
                        lineHeight = 16.sp
                    )
                }
            }

            if (state.isStaleDay && rec != null) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonColors.AmberTint,
                    border = BorderStroke(1.dp, NeonColors.AmberBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "发现 ${rec.day} 的未完成断点，如原楼层已删可点右上角图标重置进度。",
                            fontSize = 11.5.sp,
                            color = NeonColors.Amber,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onOpenPost(rec?.parentPid ?: 0L) },
                    enabled = !state.isBusy,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, NeonColors.BorderStrong)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = NeonColors.InkSoft
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("打开原帖查看", fontSize = 12.5.sp, color = NeonColors.Ink)
                }
                if (hasProgress) {
                    OutlinedButton(
                        onClick = onRequestReset,
                        enabled = !state.isBusy,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonColors.RoseBorder)
                    ) {
                        Text("重置进度", fontSize = 12.5.sp, color = NeonColors.Rose)
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(enabled = !state.isBusy) { onAllowedChange(!state.allowed) }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Checkbox(
                    checked = state.allowed,
                    onCheckedChange = onAllowedChange,
                    enabled = !state.isBusy,
                    colors = CheckboxDefaults.colors(
                        checkedColor = NeonColors.Emerald,
                        uncheckedColor = NeonColors.Muted
                    )
                )
                Text(
                    text = "我已确认吧务指定此帖，并允许自动回帖与点赞。",
                    fontSize = 12.5.sp,
                    color = NeonColors.Ink
                )
            }

            if (step == Step.REPLY_PENDING || step == Step.LIKE_PENDING) {
                val isReply = step == Step.REPLY_PENDING
                val label = if (isReply) "回复" else "点赞"
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = NeonColors.RoseTint,
                    border = BorderStroke(1.dp, NeonColors.RoseBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "上次${label}结果待人工核对",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Rose
                        )
                        if (rec != null && rec.sentAt > 0) {
                            Text(
                                text = "发送时间 · ${DateFormat.getDateTimeInstance().format(Date(rec.sentAt))}",
                                fontSize = 11.5.sp,
                                color = NeonColors.InkSoft
                            )
                        }
                        if (!isReply && rec != null) {
                            Text(
                                text = "待核对点赞目标 · 本人第 ${rec.floor} 楼（回复编号 ${rec.pid}）",
                                fontSize = 11.5.sp,
                                color = NeonColors.InkSoft
                            )
                        }
                        if (isReply && completed == 0) {
                            Text(
                                text = "请打开原帖检查首条评论「3」是否已发出。若已发出，粘贴该楼层的分享链接以继续后 3 条楼中楼。",
                                fontSize = 12.sp,
                                color = NeonColors.InkSoft,
                                lineHeight = 17.sp
                            )
                            OutlinedTextField(
                                value = state.recoveryLink,
                                onValueChange = onRecoveryLinkChange,
                                enabled = !state.isBusy,
                                label = { Text("本轮首条评论的楼层链接", fontSize = 12.sp) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(10.dp),
                                colors = expTextFieldColors()
                            )
                        } else if (isReply && rec != null) {
                            Text(
                                text = "待核对第 ${completed + 1} / $REPLY_COUNT 条楼中楼 · 所属楼层编号 ${rec.parentPid}",
                                fontSize = 12.sp,
                                color = NeonColors.InkSoft
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onReconcile(true) },
                                enabled = !state.isBusy && state.allowed,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Emerald)
                            ) {
                                Text("确认已$label", fontSize = 12.5.sp)
                            }
                            OutlinedButton(
                                onClick = { onReconcile(false) },
                                enabled = !state.isBusy && state.allowed,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(1.dp, NeonColors.BorderStrong)
                            ) {
                                Text("确认未$label", fontSize = 12.5.sp, color = NeonColors.Ink)
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onStartOrContinue,
                        enabled = !state.isBusy && (step == Step.FINISHED || (state.allowed && state.parsedInterval != null)),
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (step == Step.FINISHED) NeonColors.Emerald else NeonColors.Brand,
                            contentColor = Color.White
                        )
                    ) {
                        Icon(
                            imageVector = when (step) {
                                Step.FINISHED -> Icons.Rounded.Refresh
                                else -> Icons.Rounded.PlayArrow
                            },
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = when (step) {
                                Step.FINISHED -> "只刷新经验"
                                Step.REPLIED -> "继续点赞"
                                else -> if (completed > 0) "继续楼中楼回复" else "手动开始"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    if (state.isRunningTask) {
                        OutlinedButton(
                            onClick = onStop,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, NeonColors.RoseBorder)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Stop,
                                contentDescription = "停止",
                                tint = NeonColors.Rose,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("停止", color = NeonColors.Rose)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ExperienceStatusCard(state: ExperienceUiState) {
    val accent = when (state.statusTone) {
        ExpStatusTone.SUCCESS -> NeonColors.Emerald
        ExpStatusTone.WARN -> NeonColors.Amber
        ExpStatusTone.ERROR -> NeonColors.Rose
        ExpStatusTone.BUSY -> NeonColors.BrandText
        ExpStatusTone.READY -> NeonColors.InkSoft
    }
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (state.isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = NeonColors.Brand,
                    trackColor = NeonColors.SegmentTrack
                )
            }
            if (state.statusText.isNotEmpty()) {
                Row(verticalAlignment = Alignment.Top) {
                    if (state.statusTone == ExpStatusTone.SUCCESS) {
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
}

@Composable
private fun expTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = NeonColors.Ink,
    unfocusedTextColor = NeonColors.Ink,
    focusedBorderColor = NeonColors.Brand,
    unfocusedBorderColor = NeonColors.BorderStrong,
    focusedLabelColor = NeonColors.BrandText,
    unfocusedLabelColor = NeonColors.Muted,
    cursorColor = NeonColors.Brand
)

private fun openTiebaThread(context: Context, tid: Long, pid: Long = 0L) {
    val deepLink = Uri.parse("com.baidu.tieba://unidispatch/pb?tid=$tid&kz=$tid").buildUpon()
        .apply { if (pid > 0L) appendQueryParameter("pid", pid.toString()) }
        .build()
    try {
        val official = Intent(Intent.ACTION_VIEW, deepLink).apply {
            setPackage("com.baidu.tieba")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(official)
        return
    } catch (_: ActivityNotFoundException) {
    } catch (_: Exception) {
    }

    try {
        val anyClient = Intent(Intent.ACTION_VIEW, deepLink).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(anyClient)
        return
    } catch (_: ActivityNotFoundException) {
    } catch (_: Exception) {
    }

    val webUrl = if (pid > 0L) {
        "https://tieba.baidu.com/p/$tid?pid=$pid#$pid"
    } else {
        "https://tieba.baidu.com/p/$tid"
    }
    try {
        Toast.makeText(context, "未检测到贴吧 App，已改用浏览器打开原帖", Toast.LENGTH_SHORT).show()
        context.startActivity(
            Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    } catch (_: Exception) {
        Toast.makeText(context, "无法打开链接，请手动访问 $webUrl", Toast.LENGTH_LONG).show()
    }
}
