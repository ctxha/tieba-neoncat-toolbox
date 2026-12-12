package com.tiebatoolbox.android.experience

import android.Manifest
import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Stop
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.sign.core.TiebaAccount
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard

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
    val lifecycleOwner = LocalLifecycleOwner.current
    var batteryExempt by remember { mutableStateOf(isBatteryOptimizationIgnored(context)) }

    DisposableEffect(lifecycleOwner, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                batteryExempt = isBatteryOptimizationIgnored(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notifyPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }

    fun ensureNotifyPermissionIfNeeded() {
        if (state.backgroundEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(account?.id, account?.bduss) {
        vm.syncAccount(account)
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            ExperienceHeaderBar(
                finishedCount = state.finishedCount,
                totalCount = state.threads.size,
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
            item(key = "exp-account") {
                ExperienceAccountCard(
                    account = account,
                    verifiedName = state.verifiedName,
                    uid = state.uid,
                    onGoToSign = onGoToSign
                )
            }

            item(key = "exp-input") {
                ExperienceOneClickCard(
                    state = state,
                    accountBound = account != null,
                    batteryExempt = batteryExempt,
                    onInputChange = vm::updateInput,
                    onAddLinks = { vm.addLinksFromInput() },
                    onIntervalChange = vm::updateInterval,
                    onBackgroundToggle = { enabled ->
                        vm.setBackgroundEnabled(enabled)
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(
                                context,
                                Manifest.permission.POST_NOTIFICATIONS
                            ) == PackageManager.PERMISSION_GRANTED
                            if (!granted) {
                                notifyPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        }
                    },
                    onRequestBatteryExempt = { requestBatteryOptimizationExemption(context) },
                    onSkipPostedToggle = vm::setSkipPostedEnabled,
                    onRunAll = {
                        ensureNotifyPermissionIfNeeded()
                        vm.runAll(account)
                    },
                    onStop = vm::stopRunning
                )
            }

            if (state.isBusy || state.statusText.isNotEmpty()) {
                item(key = "exp-status") {
                    ExperienceStatusCard(state = state)
                }
            }

            if (state.threads.isNotEmpty()) {
                item(key = "exp-list-header") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "已保存帖子（今日完成 ${state.finishedCount} / ${state.threads.size}）",
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = NeonColors.InkSoft
                        )
                        if (!state.isBusy) {
                            TextButton(
                                onClick = vm::clearAllThreads,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.DeleteSweep,
                                    contentDescription = null,
                                    tint = NeonColors.Muted,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("清空列表", fontSize = 11.5.sp, color = NeonColors.Muted)
                            }
                        }
                    }
                }

                items(items = state.threads, key = { it.tid }) { item ->
                    ExperienceThreadCard(
                        item = item,
                        busy = state.isBusy,
                        accountBound = account != null,
                        onRunSingle = {
                            ensureNotifyPermissionIfNeeded()
                            vm.runSingleThread(account, item.tid)
                        },
                        onOpenPost = { pid -> openTiebaThread(context, item.tid, pid) },
                        onReset = { vm.resetThread(account, item.tid) },
                        onRemove = { vm.removeThread(item.tid) }
                    )
                }
            }

            item(key = "exp-bottom-spacer") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }
}

@Composable
private fun ExperienceHeaderBar(
    finishedCount: Int,
    totalCount: Int,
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
                                text = if (totalCount > 0) "多帖 $finishedCount/$totalCount" else "多帖一键",
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NeonColors.Amber,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp)
                            )
                        }
                    }
                    Text(
                        text = "1+3+自赞 · 可切后台继续 · 已发过自动跳过",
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
                .padding(horizontal = 14.dp, vertical = 11.dp),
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
                        "当前账号 · ${verifiedName.ifBlank { account.displayName }}"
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
                        account == null -> "复用「贴吧签到」的本地账号，请先前往绑定"
                        uid > 0L -> "UID $uid · 已就绪"
                        else -> "复用「贴吧签到」当前选中的账号"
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
private fun ExperienceOneClickCard(
    state: ExperienceUiState,
    accountBound: Boolean,
    batteryExempt: Boolean,
    onInputChange: (String) -> Unit,
    onAddLinks: () -> Unit,
    onIntervalChange: (String) -> Unit,
    onBackgroundToggle: (Boolean) -> Unit,
    onRequestBatteryExempt: () -> Unit,
    onSkipPostedToggle: (Boolean) -> Unit,
    onRunAll: () -> Unit,
    onStop: () -> Unit
) {
    val parsedCount = state.parsedInputTids.size
    val totalRunnable = state.totalRunnableCount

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
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "帖子链接（支持一次粘贴多条自动保存）",
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink
                )
                if (parsedCount > 0 && !state.isBusy) {
                    TextButton(
                        onClick = onAddLinks,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.BookmarkAdd,
                            contentDescription = null,
                            tint = NeonColors.BrandText,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text("保存链接（$parsedCount）", fontSize = 12.sp, color = NeonColors.BrandText)
                    }
                }
            }

            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                enabled = !state.isBusy,
                placeholder = {
                    Text(
                        "粘贴 1 条或多条贴吧帖子链接（换行或空格分隔），下次打开直接一键完成",
                        fontSize = 12.sp
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2,
                maxLines = 4,
                shape = RoundedCornerShape(12.dp),
                colors = expTextFieldColors()
            )

            if (state.input.isNotBlank() && parsedCount == 0) {
                Text(
                    text = "暂未识别到有效贴吧链接（支持 tieba.baidu.com/p/...、jump2.bdimg.com/p/...）。",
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
                    label = { Text("间隔(秒)", fontSize = 11.5.sp) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(96.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = expTextFieldColors()
                )
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    for (sec in listOf(10, 15, 20, 30)) {
                        val selected = state.interval == sec.toString()
                        FilterChip(
                            selected = selected,
                            enabled = !state.isBusy,
                            onClick = { onIntervalChange(sec.toString()) },
                            label = { Text("${sec}s", fontSize = 11.sp) },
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

            if (state.interval.isNotBlank() && state.parsedInterval == null) {
                Text(
                    text = "回复间隔需在 1 至 3600 秒之间。",
                    fontSize = 11.5.sp,
                    color = NeonColors.Rose
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FilterChip(
                    selected = state.backgroundEnabled,
                    onClick = { onBackgroundToggle(!state.backgroundEnabled) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text("后台继续运行", fontSize = 11.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonColors.EmeraldTint,
                        selectedLabelColor = NeonColors.Emerald,
                        selectedLeadingIconColor = NeonColors.Emerald,
                        labelColor = NeonColors.InkSoft
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = state.backgroundEnabled,
                        borderColor = NeonColors.Border,
                        selectedBorderColor = NeonColors.EmeraldBorder
                    )
                )
                FilterChip(
                    selected = state.skipPostedEnabled,
                    enabled = !state.isBusy,
                    onClick = { onSkipPostedToggle(!state.skipPostedEnabled) },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.FastForward,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp)
                        )
                    },
                    label = { Text("已发过直接跳过", fontSize = 11.5.sp) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = NeonColors.BrandTint,
                        selectedLabelColor = NeonColors.BrandText,
                        selectedLeadingIconColor = NeonColors.BrandText,
                        labelColor = NeonColors.InkSoft
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = !state.isBusy,
                        selected = state.skipPostedEnabled,
                        borderColor = NeonColors.Border,
                        selectedBorderColor = NeonColors.BrandBorder
                    )
                )
            }

            if (state.backgroundEnabled && !batteryExempt) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonColors.AmberTint,
                    border = BorderStroke(1.dp, NeonColors.AmberBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onRequestBatteryExempt() }
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "国产手机切后台可能冻结进程，点此设为「允许后台 / 忽略电池优化」",
                            fontSize = 11.5.sp,
                            color = NeonColors.Amber,
                            lineHeight = 16.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = "去开启 ›",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Amber
                        )
                    }
                }
            }

            if (state.isRunningTask) {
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
                    Text("停止执行", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            } else {
                Button(
                    onClick = onRunAll,
                    enabled = !state.isBusy && accountBound && totalRunnable > 0 && state.parsedInterval != null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = NeonColors.Brand,
                        contentColor = Color.White
                    )
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = when {
                            totalRunnable > 1 -> "一键完成全部（$totalRunnable 帖）"
                            totalRunnable == 1 -> "一键完成（1 帖）"
                            else -> "一键完成"
                        },
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun ExperienceThreadCard(
    item: ExpThreadItem,
    busy: Boolean,
    accountBound: Boolean,
    onRunSingle: () -> Unit,
    onOpenPost: (Long) -> Unit,
    onReset: () -> Unit,
    onRemove: () -> Unit
) {
    val step = item.step
    val completed = item.completed
    val hasProgress = completed > 0 || step != Step.READY
    val badgeLabel = when {
        item.isRunning -> "执行中"
        step == Step.FINISHED -> "今日已完成"
        step == Step.REPLIED -> "待自赞"
        completed > 0 -> "进度 $completed/$REPLY_COUNT"
        else -> "待执行"
    }
    val badgeColor = when {
        item.isRunning -> NeonColors.BrandText
        step == Step.FINISHED -> NeonColors.Emerald
        completed > 0 || step == Step.REPLIED -> NeonColors.Amber
        else -> NeonColors.Muted
    }

    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 13.dp, vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.title.ifBlank { "帖子 ${item.tid}" },
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = badgeLabel,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = badgeColor
                        )
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = buildString {
                            if (item.forum.isNotBlank()) append(item.forum).append("吧 · ")
                            append("帖号 ").append(item.tid)
                            append(" · 回复 ").append(completed).append("/").append(REPLY_COUNT)
                            if (item.record.liked) {
                                append(" · 已自赞")
                            } else if (step == Step.FINISHED) {
                                append(" · 自赞跳过")
                            }
                        },
                        fontSize = 11.5.sp,
                        color = NeonColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(
                    onClick = onRunSingle,
                    enabled = !busy && accountBound,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (step == Step.FINISHED) Icons.Rounded.Refresh else Icons.Rounded.PlayArrow,
                        contentDescription = if (step == Step.FINISHED) "刷新经验" else "立即执行此帖",
                        tint = if (step == Step.FINISHED) NeonColors.Emerald else NeonColors.BrandText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(
                    onClick = { onOpenPost(item.record.parentPid) },
                    enabled = !busy,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                        contentDescription = "打开原帖",
                        tint = NeonColors.InkSoft,
                        modifier = Modifier.size(17.dp)
                    )
                }
                if (hasProgress) {
                    IconButton(
                        onClick = onReset,
                        enabled = !busy,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Replay,
                            contentDescription = "重置此帖进度",
                            tint = NeonColors.Amber,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                IconButton(
                    onClick = onRemove,
                    enabled = !busy,
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "移除此帖",
                        tint = NeonColors.Muted,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }

            val totalSteps = REPLY_COUNT + 1
            val doneSteps = completed + if (item.record.liked || step == Step.FINISHED) 1 else 0
            LinearProgressIndicator(
                progress = { doneSteps.toFloat() / totalSteps.toFloat() },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(999.dp)),
                color = when {
                    step == Step.FINISHED -> NeonColors.Emerald
                    item.isRunning -> NeonColors.Brand
                    else -> NeonColors.Amber
                },
                trackColor = NeonColors.SegmentTrack
            )

            if (item.lastMessage.isNotBlank()) {
                Text(
                    text = item.lastMessage,
                    fontSize = 11.5.sp,
                    color = if (step == Step.FINISHED) NeonColors.Emerald else NeonColors.InkSoft,
                    lineHeight = 16.sp
                )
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
                .padding(13.dp),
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

private fun isBatteryOptimizationIgnored(context: Context): Boolean {
    val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return true
    return runCatching { pm.isIgnoringBatteryOptimizations(context.packageName) }.getOrDefault(false)
}

@SuppressLint("BatteryLife")
private fun requestBatteryOptimizationExemption(context: Context) {
    val pkgUri = Uri.parse("package:${context.packageName}")
    val intents = listOf(
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkgUri),
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkgUri)
    )
    for (intent in intents) {
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return
        } catch (_: Exception) {
        }
    }
    Toast.makeText(context, "请在系统设置中将本应用电池策略设为「无限制 / 允许完全后台行为」", Toast.LENGTH_LONG).show()
}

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
