package com.tiebatoolbox.android.desk.ui

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import com.tiebatoolbox.android.desk.core.PostKind
import com.tiebatoolbox.android.desk.core.ResolvedAccount
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.desk.core.ForumGroup
import com.tiebatoolbox.android.desk.core.ForumSortMode
import com.tiebatoolbox.android.desk.core.ReplyRecord
import com.tiebatoolbox.android.desk.core.Reports
import com.tiebatoolbox.android.desk.core.SearchChannel
import com.tiebatoolbox.android.desk.core.TiebaClient
import com.tiebatoolbox.android.desk.core.WorkbookReport
import com.tiebatoolbox.android.desk.ui.DeskUiState
import com.tiebatoolbox.android.desk.ui.DeskViewModel
import com.tiebatoolbox.android.desk.ui.NeonCatTheme
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.desk.ui.StatusTone
import com.tiebatoolbox.android.desk.ui.ViewTab
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

private const val REPO_URL = "https://github.com/ctxha/tieba-neoncat-toolbox"
private const val PREF_NAME = "tieba_toolbox_desk_prefs"
private const val KEY_NOTICE_SEEN = "free_notice_seen_v1"

private data class SavedForumsScroll(
    val anchorKey: Any?,
    val index: Int,
    val offset: Int,
    val bannerVisible: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TiebaDeskApp(
    vm: DeskViewModel = viewModel(),
    onOpenThemeSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val state by vm.state.collectAsState()
    val avatar = state.displayedAccount?.let { account ->
        key(account) {
            val image by produceState<ImageBitmap?>(null, account) {
                value = withContext(Dispatchers.IO) { loadAvatar(account) }
            }
            image
        }
    }
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE) }
    val listState = rememberLazyListState()

    var selectedReply by remember { mutableStateOf<ReplyRecord?>(null) }
    var showExportMenu by remember { mutableStateOf(false) }
    var showNoticeBanner by remember { mutableStateOf(true) }
    var showNoticeDialog by remember { mutableStateOf(!prefs.getBoolean(KEY_NOTICE_SEEN, false)) }
    var savedForumsScroll by remember { mutableStateOf<SavedForumsScroll?>(null) }
    var pendingRestoreForums by remember { mutableStateOf(false) }
    var pendingScrollToPosts by remember { mutableStateOf(false) }

    fun saveForumsScrollSnapshot() {
        val firstVisible = listState.layoutInfo.visibleItemsInfo.firstOrNull()
        savedForumsScroll = SavedForumsScroll(
            anchorKey = firstVisible?.key,
            index = listState.firstVisibleItemIndex,
            offset = listState.firstVisibleItemScrollOffset,
            bannerVisible = showNoticeBanner
        )
    }

    fun returnToAllForums() {
        val needsRestore = state.tab != ViewTab.FORUMS || state.selectedForum != null || state.searchQuery.isNotEmpty()
        vm.returnToAllForums()
        if (needsRestore && savedForumsScroll != null) {
            pendingRestoreForums = true
        }
    }

    LaunchedEffect(state.datasetGeneration) {
        savedForumsScroll = null
        pendingRestoreForums = false
        pendingScrollToPosts = false
        if (state.datasetGeneration > 0) {
            listState.scrollToItem(0, 0)
        }
    }

    LaunchedEffect(pendingRestoreForums, state.tab, state.selectedForum, state.searchQuery) {
        if (!pendingRestoreForums) return@LaunchedEffect
        if (state.tab != ViewTab.FORUMS || state.selectedForum != null || state.searchQuery.isNotEmpty()) return@LaunchedEffect
        pendingRestoreForums = false
        val saved = savedForumsScroll ?: return@LaunchedEffect
        val headerCount = if (showNoticeBanner) 4 else 3
        val groups = state.visibleGroups
        val keyStr = saved.anchorKey as? String
        val targetIndex = if (keyStr != null && keyStr.startsWith("forum:")) {
            val forumName = keyStr.removePrefix("forum:")
            val found = groups.indexOfFirst { it.name == forumName }
            if (found >= 0) headerCount + found else {
                val delta = (if (showNoticeBanner) 1 else 0) - (if (saved.bannerVisible) 1 else 0)
                (saved.index + delta).coerceAtLeast(0)
            }
        } else {
            val delta = (if (showNoticeBanner) 1 else 0) - (if (saved.bannerVisible) 1 else 0)
            (saved.index + delta).coerceAtLeast(0)
        }
        val maxIndex = (headerCount + groups.size - 1).coerceAtLeast(0)
        listState.scrollToItem(targetIndex.coerceAtMost(maxIndex), saved.offset.coerceAtLeast(0))
    }

    LaunchedEffect(pendingScrollToPosts, state.tab) {
        if (!pendingScrollToPosts || state.tab != ViewTab.POSTS) return@LaunchedEffect
        pendingScrollToPosts = false
        val filterBarIndex = if (showNoticeBanner) 3 else 2
        if (listState.firstVisibleItemIndex > filterBarIndex) {
            listState.scrollToItem(filterBarIndex, 0)
        }
    }

    BackHandler(
        enabled = selectedReply == null &&
            !showNoticeDialog &&
            (state.tab == ViewTab.POSTS || state.selectedForum != null)
    ) {
        returnToAllForums()
    }

    fun openRepoUrl() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
        } catch (e: Exception) {
            Toast.makeText(context, "无法打开浏览器：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    fun copyRepoUrl() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("GitHub 仓库地址", REPO_URL))
        Toast.makeText(context, "已复制官方 GitHub 链接", Toast.LENGTH_SHORT).show()
    }

    val openCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val name = queryFileName(context, uri) ?: "已导入.csv"
            vm.importCsv({ context.contentResolver.openInputStream(uri) }, name)
        }
    }

    val saveCsvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv")
    ) { uri ->
        if (uri != null) {
            vm.exportCsv({ context.contentResolver.openOutputStream(uri) }) { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    val saveExcelLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    ) { uri ->
        if (uri != null) {
            vm.exportExcel(
                templateProvider = { context.assets.open("desk-template.xlsx") },
                outputProvider = { context.contentResolver.openOutputStream(uri) }
            ) { msg ->
                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun shareFile(asExcel: Boolean) {
        val snapshot = state.records
        val sortMode = state.sortMode
        if (snapshot.isEmpty()) return
        scope.launch {
            try {
                val outFile = withContext(Dispatchers.IO) {
                    val dir = File(context.cacheDir, "exports").apply { mkdirs() }
                    val ext = if (asExcel) "xlsx" else "csv"
                    val namePart = if (asExcel) "${state.fileLabel}_工作簿_${sortMode.shortLabel}" else "${state.fileLabel}_明细"
                    val file = File(dir, "$namePart.$ext")
                    if (asExcel) {
                        context.assets.open("desk-template.xlsx").use { tpl ->
                            FileOutputStream(file).use { out -> WorkbookReport.save(tpl, snapshot, out, sortMode) }
                        }
                    } else {
                        FileOutputStream(file).use { out -> Reports.writeDetailCsv(snapshot, out, true) }
                    }
                    file
                }
                val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
                val mime = if (asExcel) {
                    "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
                } else {
                    "text/csv"
                }
                val intent = Intent(Intent.ACTION_SEND).apply {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(intent, "分享导出文件"))
            } catch (e: Exception) {
                Toast.makeText(context, "分享失败：${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Scaffold(
        modifier = modifier,
        containerColor = Color.Transparent,
        topBar = {
            HeaderBar(
                isBusy = state.isBusy,
                hasData = state.records.isNotEmpty(),
                sortMode = state.sortMode,
                showExportMenu = showExportMenu,
                onToggleExportMenu = { showExportMenu = it },
                onOpenTheme = onOpenThemeSettings,
                onShowNotice = { showNoticeDialog = true },
                onOpenCsv = { openCsvLauncher.launch(arrayOf("text/*", "application/octet-stream")) },
                onRecheck = { vm.recheckGrades() },
                onExportExcel = {
                    showExportMenu = false
                    saveExcelLauncher.launch("${state.fileLabel}_工作簿_${state.sortMode.shortLabel}.xlsx")
                },
                onExportCsv = {
                    showExportMenu = false
                    saveCsvLauncher.launch("${state.fileLabel}.csv")
                },
                onShareExcel = {
                    showExportMenu = false
                    shareFile(asExcel = true)
                },
                onShareCsv = {
                    showExportMenu = false
                    shareFile(asExcel = false)
                }
            )
        },
        bottomBar = {
            StatusFooter(state = state)
        }
    ) { innerPadding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showNoticeBanner) {
                item(key = "free-notice-banner") {
                    FreeNoticeBanner(
                        onOpenRepo = ::openRepoUrl,
                        onCopyRepo = ::copyRepoUrl,
                        onDismiss = { showNoticeBanner = false }
                    )
                }
            }

            item(key = "collect-card") {
                CollectCard(
                    state = state,
                    avatar = avatar,
                    onKindChange = vm::setQueryKind,
                    onThreadChange = vm::setThreadInput,
                    onChannelChange = vm::setSearchChannel,
                    onTargetChange = vm::setTargetInput,
                    onVerifyToggle = vm::setVerifyGrades,
                    onStart = {
                        focusManager.clearFocus()
                        vm.startCollect()
                    },
                    onStop = vm::stopTask
                )
            }

            item(key = "kpi-row") {
                KpiGrid(state = state)
            }

            item(key = "filter-bar") {
                FilterControlsCard(
                    state = state,
                    onTabChange = { targetTab ->
                        if (targetTab == ViewTab.FORUMS) {
                            returnToAllForums()
                        } else {
                            if (state.tab == ViewTab.FORUMS && state.selectedForum == null) {
                                saveForumsScrollSnapshot()
                            }
                            vm.setTab(ViewTab.POSTS)
                            pendingScrollToPosts = true
                        }
                    },
                    onReturnToAllForums = ::returnToAllForums,
                    onSortModeChange = vm::setSortMode,
                    onSearchChange = vm::setSearchQuery,
                    onForumSelect = { forumName ->
                        if (forumName == null && state.tab == ViewTab.FORUMS && state.selectedForum != null) {
                            returnToAllForums()
                        } else {
                            if (state.tab == ViewTab.FORUMS && state.selectedForum == null && forumName != null) {
                                saveForumsScrollSnapshot()
                            }
                            vm.setSelectedForum(forumName)
                        }
                    },
                    onOnlyMissingToggle = vm::setOnlyMissing
                )
            }

            if (state.tab == ViewTab.FORUMS) {
                val groups = state.visibleGroups
                if (groups.isEmpty()) {
                    item(key = "empty-forums") {
                        EmptyStateCard(state)
                    }
                } else {
                    items(groups, key = { "forum:${it.name}" }) { group ->
                        ForumGroupCard(
                            group = group,
                            onClick = {
                                if (state.selectedForum == null) {
                                    saveForumsScrollSnapshot()
                                }
                                vm.openForumDetail(group.name)
                                pendingScrollToPosts = true
                            }
                        )
                    }
                }
            } else {
                val replies = state.visibleReplies
                if (replies.isEmpty()) {
                    item(key = "empty-posts") {
                        EmptyStateCard(state)
                    }
                } else {
                    items(replies, key = { it.recordKey }) { reply ->
                        ReplyItemCard(
                            reply = reply,
                            onClick = { selectedReply = reply }
                        )
                    }
                }
            }

            item(key = "bottom-space") {
                Spacer(modifier = Modifier.height(6.dp))
            }
        }
    }

    if (showNoticeDialog) {
        FreeNoticeDialog(
            onOpenRepo = ::openRepoUrl,
            onCopyRepo = ::copyRepoUrl,
            onDismiss = {
                prefs.edit().putBoolean(KEY_NOTICE_SEEN, true).apply()
                showNoticeDialog = false
            }
        )
    }

    val activeReply = selectedReply
    if (activeReply != null) {
        fun openBrowserUrl(targetUrl: String) {
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(targetUrl)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Toast.makeText(context, "无法打开浏览器：${e.message}", Toast.LENGTH_SHORT).show()
            }
        }

        fun openInTiebaApp(reply: ReplyRecord) {
            val deepLink = Reports.buildTiebaAppDeepLink(reply)
            val fallbackWeb = Reports.cleanThreadUrl(reply.url)
            if (deepLink != null) {
                try {
                    val official = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink)).apply {
                        setPackage("com.baidu.tieba")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(official)
                    return
                } catch (_: ActivityNotFoundException) {
                } catch (_: Exception) {
                }
                try {
                    val anyClient = Intent(Intent.ACTION_VIEW, Uri.parse(deepLink)).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(anyClient)
                    return
                } catch (_: ActivityNotFoundException) {
                } catch (_: Exception) {
                }
            }
            if (fallbackWeb != null) {
                Toast.makeText(context, "未检测到贴吧 App，已改用浏览器打开主帖", Toast.LENGTH_SHORT).show()
                openBrowserUrl(fallbackWeb)
            } else {
                Toast.makeText(context, "无法识别该贴吧链接", Toast.LENGTH_SHORT).show()
            }
        }

        val inThread = state.resultKind == PostKind.IN_THREAD
        ReplyDetailSheet(
            reply = activeReply,
            inThread = inThread,
            onDismiss = { selectedReply = null },
            onCopyContent = { text ->
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("贴吧发言正文", text))
                Toast.makeText(context, "已复制发言正文", Toast.LENGTH_SHORT).show()
            },
            onCopyLink = { reply ->
                val link = if (inThread) reply.url else Reports.cleanThreadUrl(reply.url) ?: reply.url
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("贴吧原帖链接", link))
                Toast.makeText(context, if (inThread) "已复制回复链接" else "已复制主帖链接，可直接粘贴到贴吧 App 或浏览器", Toast.LENGTH_SHORT).show()
            },
            onOpenInApp = { reply -> openInTiebaApp(reply) },
            onOpenInBrowser = { reply ->
                val cleanUrl = Reports.cleanThreadUrl(reply.url)
                if (cleanUrl != null) {
                    openBrowserUrl(cleanUrl)
                } else {
                    Toast.makeText(context, "无法识别该贴吧链接", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@Composable
private fun HeaderBar(
    isBusy: Boolean,
    hasData: Boolean,
    sortMode: ForumSortMode,
    showExportMenu: Boolean,
    onToggleExportMenu: (Boolean) -> Unit,
    onOpenTheme: () -> Unit,
    onShowNotice: () -> Unit,
    onOpenCsv: () -> Unit,
    onRecheck: () -> Unit,
    onExportExcel: () -> Unit,
    onExportCsv: () -> Unit,
    onShareExcel: () -> Unit,
    onShareCsv: () -> Unit
) {
    FrostedBar {
        Column(modifier = Modifier.statusBarsPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                NeonCatBadgeIcon(modifier = Modifier.size(34.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "贴吧发言查询",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Ink,
                            maxLines = 1,
                            softWrap = false,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        Spacer(modifier = Modifier.width(5.dp))
                        PillTag(
                            text = "氖猫版",
                            fg = NeonColors.BrandText,
                            bg = NeonColors.BrandTint,
                            border = NeonColors.BrandBorder
                        )
                    }
                    Text(
                        text = "免费开源 · 同吧复用 · Excel 导出",
                        fontSize = 11.sp,
                        color = NeonColors.Muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                IconButton(onClick = onOpenTheme, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Palette,
                        contentDescription = "主题与磨砂设置",
                        tint = NeonColors.BrandText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onShowNotice, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Campaign,
                        contentDescription = "免费开源公告",
                        tint = NeonColors.BrandText,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onOpenCsv, enabled = !isBusy, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = "打开 CSV",
                        tint = if (!isBusy) NeonColors.InkSoft else NeonColors.Faint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                IconButton(onClick = onRecheck, enabled = !isBusy && hasData, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "补查等级",
                        tint = if (!isBusy && hasData) NeonColors.InkSoft else NeonColors.Faint,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Box {
                    IconButton(onClick = { onToggleExportMenu(true) }, enabled = !isBusy && hasData, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Rounded.Download,
                            contentDescription = "导出",
                            tint = if (!isBusy && hasData) NeonColors.Emerald else NeonColors.Faint,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showExportMenu,
                        onDismissRequest = { onToggleExportMenu(false) }
                    ) {
                        DropdownMenuItem(
                            text = { Text("导出 Excel 工作簿（${sortMode.shortLabel}）") },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null, tint = NeonColors.Emerald) },
                            onClick = onExportExcel
                        )
                        DropdownMenuItem(
                            text = { Text("导出明细 CSV (.csv)") },
                            leadingIcon = { Icon(Icons.Rounded.Download, contentDescription = null, tint = NeonColors.BrandText) },
                            onClick = onExportCsv
                        )
                        HorizontalDivider()
                        DropdownMenuItem(
                            text = { Text("分享 Excel（${sortMode.shortLabel}）") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null, tint = NeonColors.Emerald) },
                            onClick = onShareExcel
                        )
                        DropdownMenuItem(
                            text = { Text("分享 CSV 到其他应用") },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null, tint = NeonColors.BrandText) },
                            onClick = onShareCsv
                        )
                    }
                }
            }
            HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
        }
    }
}

@Composable
private fun NeonCatBadgeIcon(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(NeonColors.Brand, NeonColors.BrandCyan),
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
        val eyeR = w * 0.058f
        drawCircle(NeonColors.Brand, radius = eyeR, center = Offset(w * 0.37f, h * 0.54f))
        drawCircle(NeonColors.Brand, radius = eyeR, center = Offset(w * 0.63f, h * 0.54f))
        drawCircle(NeonColors.BrandCyan, radius = w * 0.042f, center = Offset(w * 0.50f, h * 0.63f))
    }
}

private suspend fun loadAvatar(account: ResolvedAccount): ImageBitmap? {
    try {
        val bytes = TiebaClient.fetchAvatar(account) ?: return null
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
        if (opts.outWidth !in 1..4096 || opts.outHeight !in 1..4096) return null
        opts.inJustDecodeBounds = false
        opts.inSampleSize = 1
        while (maxOf(opts.outWidth, opts.outHeight) / opts.inSampleSize > 512) opts.inSampleSize *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)?.asImageBitmap()
    } catch (e: kotlinx.coroutines.CancellationException) {
        throw e
    } catch (_: Exception) {
        return null
    }
}

@Composable
private fun ProfileDialog(
    input: String,
    channel: SearchChannel,
    initial: ResolvedAccount?,
    initialAvatar: ImageBitmap?,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    var account by remember { mutableStateOf(initial) }
    var image by remember { mutableStateOf(initialAvatar) }
    var attempt by remember { mutableStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(attempt) {
        error = null
        loading = true
        try {
            val profile = account ?: withContext(Dispatchers.IO) {
                TiebaClient.resolveAccount(input, channel, profileOnly = true)
            }
            account = profile
            if (image == null) image = withContext(Dispatchers.IO) { loadAvatar(profile) }
            if (image == null) error = "头像暂时不可用"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: "未能读取名片"
        } finally {
            loading = false
        }
    }
    fun copyField(label: String, value: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText(label, value))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("贴吧名片") },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (loading && account == null) Text("正在读取公开资料…")
                account?.let { profile ->
                    val name = profile.displayName.trim().ifEmpty { "未提供昵称" }
                    Box(Modifier.size(132.dp).clip(CircleShape).background(NeonColors.BrandTint),
                        contentAlignment = Alignment.Center) {
                        val bitmap = image ?: initialAvatar
                        if (bitmap != null) Image(bitmap, "账号头像", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                        else Text(name.substring(0, name.offsetByCodePoints(0, 1)), color = NeonColors.BrandText,
                            fontSize = 44.sp, fontWeight = FontWeight.Bold)
                    }
                    val label = if (profile.tiebaId.isBlank()) "UID" else "贴吧 ID"
                    val number = profile.tiebaId.ifBlank { profile.uid.toString() }
                    Text(name, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("$label  $number", fontSize = 14.sp)
                    Row {
                        if (name != "未提供昵称") TextButton(onClick = { copyField("昵称", name) }) { Text("复制昵称") }
                        TextButton(onClick = { copyField(label, number) }) { Text("复制$label") }
                    }
                }
                error?.let { Text(it, fontSize = 13.sp) }
            }
        },
        dismissButton = {
            if (!loading && error != null) TextButton(onClick = { attempt++ }) { Text("重试") }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("关闭") } }
    )
}

@Composable
private fun AccountSummary(account: ResolvedAccount, avatar: ImageBitmap?, kind: PostKind?, onView: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(NeonColors.SurfaceAlt).clickable(onClickLabel = "查看名片", onClick = onView).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(52.dp).border(1.dp, NeonColors.BorderStrong, CircleShape)
            .padding(2.dp).clip(CircleShape).background(NeonColors.BrandTint), contentAlignment = Alignment.Center) {
            if (avatar != null) {
                Image(avatar, "账号头像", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                val name = account.displayName.trim().ifEmpty { "贴" }
                Text(name.substring(0, name.offsetByCodePoints(0, 1)), color = NeonColors.BrandText,
                    fontSize = 19.sp, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(account.displayName, color = NeonColors.Ink, fontWeight = FontWeight.Bold,
                fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(if (account.tiebaId.isNotBlank()) "贴吧 ID  ${account.tiebaId}" else "UID  ${account.uid}",
                color = NeonColors.Muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (kind != null) {
            PillTag(if (kind == PostKind.IN_THREAD) kind.label else "公开${kind.label}", NeonColors.BrandText, NeonColors.BrandTint, NeonColors.BorderStrong)
        }
    }
}

@Composable
private fun <T> QueryOptions(
    options: List<T>, selection: T, enabled: Boolean, label: (T) -> String, select: (T) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(NeonColors.SegmentTrack)
            .border(1.dp, NeonColors.Border, RoundedCornerShape(9.dp))
            .padding(3.dp)
    ) {
        for (ch in options) {
            val selected = selection == ch
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (selected) NeonColors.SegmentActive else Color.Transparent)
                    .then(if (selected) Modifier.border(1.dp, NeonColors.BorderStrong, RoundedCornerShape(7.dp)) else Modifier)
                    .clickable(enabled = enabled) { select(ch) }
                    .padding(vertical = 6.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = label(ch),
                    fontSize = 12.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selected) NeonColors.BrandText else NeonColors.Muted,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    }
}

@Composable
private fun CollectCard(
    state: DeskUiState,
    avatar: ImageBitmap?,
    onKindChange: (PostKind) -> Unit,
    onThreadChange: (String) -> Unit,
    onChannelChange: (SearchChannel) -> Unit,
    onTargetChange: (String) -> Unit,
    onVerifyToggle: (Boolean) -> Unit,
    onStart: () -> Unit,
    onStop: () -> Unit
) {
    val extractedId = remember(state.searchChannel, state.targetInput) {
        if (state.searchChannel == SearchChannel.TIEBA_ID) {
            TiebaClient.extractTiebaIdDigits(state.targetInput)
        } else ""
    }
    var showProfile by remember(state.targetInput, state.searchChannel) { mutableStateOf(false) }
    if (showProfile) {
        ProfileDialog(state.targetInput.trim(), state.searchChannel, state.displayedAccount, avatar) {
            showProfile = false
        }
    }
    val placeholderText = when (state.searchChannel) {
        SearchChannel.TIEBA_ID -> "粘贴含数字贴吧 ID 的文本（自动提数，限 50 字）"
        SearchChannel.HOME_LINK -> "粘贴个人主页链接或 tb. portrait（支持带文案）"
        SearchChannel.USERNAME -> "输入百度用户名（精确匹配）"
    }

    FrostedCard(
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "目标账号",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NeonColors.Ink
                )
                TextButton(
                    enabled = !state.isBusy && state.targetInput.isNotBlank() &&
                        (state.searchChannel != SearchChannel.TIEBA_ID || extractedId.isNotEmpty()),
                    onClick = { showProfile = true }
                ) { Text("查看名片", fontSize = 13.sp) }
                if (state.searchChannel == SearchChannel.TIEBA_ID) {
                    Text(
                        text = "${state.targetInput.length}/${TiebaClient.TIEBA_ID_MAX_CHARS}",
                        fontSize = 11.sp,
                        color = if (state.targetInput.length >= TiebaClient.TIEBA_ID_MAX_CHARS) NeonColors.Amber else NeonColors.Faint
                    )
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            QueryOptions(SearchChannel.entries, state.searchChannel, !state.isBusy, { it.label }, onChannelChange)
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = state.targetInput,
                onValueChange = onTargetChange,
                enabled = !state.isBusy,
                singleLine = true,
                placeholder = {
                    Text(
                        text = placeholderText,
                        fontSize = 13.sp,
                        color = NeonColors.Faint,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                trailingIcon = {
                    if (state.targetInput.isNotEmpty() && !state.isBusy) {
                        IconButton(onClick = { onTargetChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清空", tint = NeonColors.Muted)
                        }
                    }
                },
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = NeonColors.Ink,
                    unfocusedTextColor = NeonColors.Ink,
                    cursorColor = NeonColors.BrandText,
                    focusedBorderColor = NeonColors.BrandText,
                    unfocusedBorderColor = NeonColors.BorderStrong,
                    focusedContainerColor = NeonColors.SurfaceAlt,
                    unfocusedContainerColor = NeonColors.SurfaceAlt
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onStart() }),
                modifier = Modifier.fillMaxWidth()
            )
            if (state.searchChannel == SearchChannel.TIEBA_ID && extractedId.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "将自动提取贴吧 ID：$extractedId",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = NeonColors.Emerald
                )
            }
            Spacer(modifier = Modifier.height(10.dp))
            QueryOptions(PostKind.entries, state.queryKind, !state.isBusy, {
                when (it) {
                    PostKind.REPLIES -> "回复·楼中楼"
                    PostKind.THREADS -> "主题帖（一楼）"
                    PostKind.IN_THREAD -> "按原帖查"
                }
            }, onKindChange)
            if (state.queryKind == PostKind.IN_THREAD) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = state.threadInput,
                    onValueChange = onThreadChange,
                    enabled = !state.isBusy,
                    singleLine = true,
                    placeholder = { Text("粘贴一条贴吧帖子链接", color = NeonColors.Faint, fontSize = 13.sp) },
                    trailingIcon = {
                        if (state.threadInput.isNotEmpty() && !state.isBusy) {
                            IconButton(onClick = { onThreadChange("") }) {
                                Icon(Icons.Rounded.Close, contentDescription = "清空链接", tint = NeonColors.Muted)
                            }
                        }
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = NeonColors.Ink, unfocusedTextColor = NeonColors.Ink,
                        focusedBorderColor = NeonColors.BrandText, unfocusedBorderColor = NeonColors.BorderStrong,
                        focusedContainerColor = NeonColors.SurfaceAlt, unfocusedContainerColor = NeonColors.SurfaceAlt
                    ),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onStart() }),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(4.dp))
                Text("仅查该账号在这篇帖子里的公开回复，含楼中楼。", fontSize = 12.sp, color = NeonColors.Muted)
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.clickable(enabled = !state.isBusy) { onVerifyToggle(!state.verifyGrades) }
                ) {
                    Switch(
                        checked = state.verifyGrades,
                        onCheckedChange = onVerifyToggle,
                        enabled = !state.isBusy,
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = NeonColors.Brand
                        )
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "核验作者吧等级",
                        fontSize = 13.sp,
                        color = NeonColors.InkSoft
                    )
                }

                if (!state.isBusy) {
                    Button(
                        onClick = onStart,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Brand),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (state.queryKind == PostKind.IN_THREAD) "查此帖" else "查${state.queryKind.label}", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                } else {
                    OutlinedButton(
                        onClick = onStop,
                        shape = RoundedCornerShape(10.dp),
                        border = BorderStroke(1.dp, NeonColors.RoseBorder),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = NeonColors.RoseTint,
                            contentColor = NeonColors.Rose
                        ),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Icon(Icons.Rounded.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("停止采集", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    }
                }
            }
            state.displayedAccount?.let { account ->
                Spacer(Modifier.height(10.dp))
                AccountSummary(account, avatar, state.resultKind) { showProfile = true }
            }
            AnimatedVisibility(visible = state.isBusy) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .height(3.dp)
                        .clip(CircleShape),
                    color = NeonColors.Brand,
                    trackColor = NeonColors.BrandTint
                )
            }
        }
    }
}

@Composable
private fun KpiGrid(state: DeskUiState) {
    if (state.listHidden && state.records.isEmpty()) {
        FrostedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("${state.resultKind?.label}列表受限", color = NeonColors.Amber, fontWeight = FontWeight.Bold)
                Text(
                    if (state.resultKind == PostKind.REPLIES)
                        "贴吧隐藏了主页回复列表，无法统计回复数。公开原帖内仍可能看到评论。"
                    else "贴吧隐藏了主页主题帖列表，无法统计主题帖数。",
                    color = NeonColors.InkSoft, fontSize = 13.sp
                )
            }
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        KpiCard(
            label = state.resultKind?.let { if (it == PostKind.IN_THREAD) it.label else "公开${it.label}" } ?: "公开发言",
            value = state.totalCount.toString(),
            accent = NeonColors.Brand,
            valueColor = NeonColors.Ink,
            modifier = Modifier.weight(1f)
        )
        KpiCard(
            label = "涉及贴吧",
            value = state.forumCount.toString(),
            accent = NeonColors.BrandCyan,
            valueColor = NeonColors.Ink,
            modifier = Modifier.weight(1f)
        )
        KpiCard(
            label = "有等级",
            value = state.gradedCount.toString(),
            badge = state.gradeRateText,
            accent = NeonColors.Emerald,
            valueColor = NeonColors.Emerald,
            modifier = Modifier.weight(1f)
        )
        KpiCard(
            label = "缺等级",
            value = state.missingCount.toString(),
            accent = NeonColors.Amber,
            valueColor = if (state.missingCount > 0) NeonColors.Amber else NeonColors.Faint,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun KpiCard(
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
            Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = label,
                        fontSize = 11.sp,
                        color = NeonColors.Muted,
                        maxLines = 1
                    )
                    if (badge.isNotEmpty()) {
                        Text(
                            text = badge,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Emerald
                        )
                    }
                }
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = value,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = valueColor,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun FilterControlsCard(
    state: DeskUiState,
    onTabChange: (ViewTab) -> Unit,
    onReturnToAllForums: () -> Unit,
    onSortModeChange: (ForumSortMode) -> Unit,
    onSearchChange: (String) -> Unit,
    onForumSelect: (String?) -> Unit,
    onOnlyMissingToggle: (Boolean) -> Unit
) {
    FrostedCard(
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            // Segmented switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(NeonColors.SegmentTrack)
                    .border(1.dp, NeonColors.Border, RoundedCornerShape(10.dp))
                    .padding(3.dp)
            ) {
                SegmentItem(
                    text = "按吧汇总 (${state.groups.size})",
                    selected = state.tab == ViewTab.FORUMS,
                    onClick = { onTabChange(ViewTab.FORUMS) },
                    modifier = Modifier.weight(1f)
                )
                SegmentItem(
                    text = "发言明细 (${state.records.size})",
                    selected = state.tab == ViewTab.POSTS,
                    onClick = { onTabChange(ViewTab.POSTS) },
                    modifier = Modifier.weight(1f)
                )
            }

            if (state.tab == ViewTab.POSTS && state.selectedForum != null) {
                val activeGroup = state.groups.firstOrNull { it.name == state.selectedForum }
                val activeName = activeGroup?.displayName ?: state.selectedForum.ifEmpty { Reports.MISSING_FORUM_LABEL }
                Surface(
                    shape = RoundedCornerShape(9.dp),
                    color = NeonColors.BrandTint,
                    border = BorderStroke(1.dp, NeonColors.BrandBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onReturnToAllForums)
                            .padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "返回全部贴吧",
                                tint = NeonColors.Brand,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "返回按吧汇总（当前：$activeName）",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = NeonColors.Brand,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = "全部贴吧",
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold,
                            color = NeonColors.Brand
                        )
                    }
                }
            }

            // Search input
            OutlinedTextField(
                value = state.searchQuery,
                onValueChange = onSearchChange,
                singleLine = true,
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = NeonColors.Muted, modifier = Modifier.size(18.dp))
                },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { onSearchChange("") }) {
                            Icon(Icons.Rounded.Close, contentDescription = "清除", tint = NeonColors.Muted, modifier = Modifier.size(18.dp))
                        }
                    }
                },
                placeholder = { Text("搜索吧名、帖子标题或发言内容", fontSize = 13.sp, color = NeonColors.Faint) },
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

            // Sort mode switcher (controls both forum summary and Excel export order)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "排序与 Excel 排列",
                    fontSize = 12.sp,
                    color = NeonColors.Muted
                )
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SortModePill(
                        text = ForumSortMode.BY_LEVEL.shortLabel,
                        selected = state.sortMode == ForumSortMode.BY_LEVEL,
                        onClick = { onSortModeChange(ForumSortMode.BY_LEVEL) }
                    )
                    SortModePill(
                        text = ForumSortMode.BY_COUNT.shortLabel,
                        selected = state.sortMode == ForumSortMode.BY_COUNT,
                        onClick = { onSortModeChange(ForumSortMode.BY_COUNT) }
                    )
                }
            }

            // Horizontal filter chips (onlyMissing + top forums)
            if (state.groups.isNotEmpty()) {
                val chipGroups = remember(state.groups, state.selectedForum) {
                    val top = state.groups.take(30)
                    val sel = state.selectedForum
                    if (sel != null && top.none { it.name == sel }) {
                        val extra = state.groups.firstOrNull { it.name == sel }
                        if (extra != null) listOf(extra) + top else top
                    } else {
                        top
                    }
                }
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (state.tab == ViewTab.POSTS) {
                        item(key = "chip-missing") {
                            FilterChip(
                                selected = state.onlyMissing,
                                onClick = { onOnlyMissingToggle(!state.onlyMissing) },
                                label = { Text("仅缺等级", fontSize = 12.sp) },
                                colors = FilterChipDefaults.filterChipColors(
                                    containerColor = Color.Transparent,
                                    labelColor = NeonColors.InkSoft,
                                    selectedContainerColor = NeonColors.AmberTint,
                                    selectedLabelColor = NeonColors.Amber
                                )
                            )
                        }
                    }
                    item(key = "chip-all") {
                        FilterChip(
                            selected = state.selectedForum == null,
                            onClick = { onForumSelect(null) },
                            label = { Text("全部贴吧", fontSize = 12.sp) },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = Color.Transparent,
                                labelColor = NeonColors.InkSoft,
                                selectedContainerColor = NeonColors.BrandTint,
                                selectedLabelColor = NeonColors.BrandText
                            )
                        )
                    }
                    items(chipGroups, key = { "chip:${it.name}" }) { g ->
                        FilterChip(
                            selected = state.selectedForum == g.name,
                            onClick = { onForumSelect(if (state.selectedForum == g.name) null else g.name) },
                            label = { Text("${g.displayName} (${g.replies.size})", fontSize = 12.sp) },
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
        }
    }
}

@Composable
private fun SortModePill(
    text: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) NeonColors.BrandTint else NeonColors.SurfaceAlt,
        border = BorderStroke(1.dp, if (selected) NeonColors.BrandBorder else NeonColors.Border)
    ) {
        Text(
            text = text,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) NeonColors.BrandText else NeonColors.Muted,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun SegmentItem(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) NeonColors.SegmentActive else Color.Transparent)
            .then(if (selected) Modifier.border(1.dp, NeonColors.BorderStrong, RoundedCornerShape(8.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) NeonColors.BrandText else NeonColors.Muted
        )
    }
}

@Composable
private fun ForumGroupCard(group: ForumGroup, onClick: () -> Unit) {
    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = group.displayName,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                if (group.levelsText.isNotEmpty()) {
                    PillTag(
                        text = "Lv.${group.levelsText}",
                        fg = NeonColors.Emerald,
                        bg = NeonColors.EmeraldTint,
                        border = NeonColors.EmeraldBorder
                    )
                } else {
                    PillTag(
                        text = "等级缺失",
                        fg = NeonColors.Amber,
                        bg = NeonColors.AmberTint,
                        border = NeonColors.AmberBorder
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("发言 ${group.replies.size}", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = NeonColors.InkSoft)
                    Text("有等级 ${group.gradedCount}", fontSize = 12.sp, color = NeonColors.Emerald)
                    if (group.missingCount > 0) {
                        Text("缺等级 ${group.missingCount}", fontSize = 12.sp, color = NeonColors.Amber)
                    }
                }
                Text(
                    text = group.latestTime,
                    fontSize = 11.sp,
                    color = NeonColors.Faint
                )
            }
        }
    }
}

@Composable
private fun ReplyItemCard(reply: ReplyRecord, onClick: () -> Unit) {
    FrostedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = reply.displayForum,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonColors.Ink,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    PillTag(
                        text = if (reply.hasGrade) "Lv.${reply.level}" else "缺失",
                        fg = if (reply.hasGrade) NeonColors.Emerald else NeonColors.Amber,
                        bg = if (reply.hasGrade) NeonColors.EmeraldTint else NeonColors.AmberTint,
                        border = if (reply.hasGrade) NeonColors.EmeraldBorder else NeonColors.AmberBorder
                    )
                    PillTag(
                        text = reply.type,
                        fg = NeonColors.Muted,
                        bg = NeonColors.SurfaceAlt,
                        border = NeonColors.Border
                    )
                }
                Spacer(modifier = Modifier.width(6.dp))
                Text(text = reply.time.take(16), fontSize = 11.sp, color = NeonColors.Faint)
            }
            if (reply.isThread && reply.title.isNotBlank()) {
                Spacer(Modifier.height(7.dp))
                Text(reply.title, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Spacer(modifier = Modifier.height(7.dp))
            Text(
                text = reply.content.ifBlank { "（无文本内容）" },
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = NeonColors.Ink,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (!reply.isThread && reply.title.isNotBlank()) {
                Spacer(modifier = Modifier.height(5.dp))
                Text(
                    text = "原帖：${reply.title}",
                    fontSize = 11.5.sp,
                    color = NeonColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (reply.levelSource.isNotBlank()) {
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = reply.levelSource,
                    fontSize = 11.sp,
                    color = NeonColors.Faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun EmptyStateCard(state: DeskUiState) {
    val (title, hint) = when {
        state.records.isNotEmpty() -> "没有匹配的记录" to "试试清空搜索关键词或切换贴吧筛选"
        state.isBusy -> "正在读取…" to state.statusText
        state.listHidden -> "无法从主页读取${state.resultKind?.label}" to
            "各列表的可见范围可能不同，可以切换查询类型。"
        state.statusTone == StatusTone.ERROR -> "查询未完成" to state.statusText
        state.statusTone == StatusTone.WARN -> "暂无记录" to state.statusText
        state.currentAccount != null && state.resultKind == PostKind.THREADS ->
            "未查到公开主题帖" to "这里只显示该账号自己发的一楼，参与讨论的帖子可切换到回复查询。"
        state.currentAccount != null && state.resultKind == PostKind.IN_THREAD ->
            "该帖未查到匹配的回复" to "请核对账号和原帖链接。仅能读取原帖公开展示的内容。"
        state.currentAccount != null -> "主页未查到公开回复" to "主页列表可能不完整。有帖子链接时，可用「按原帖查」核对楼层和楼中楼。"
        else -> "等待开始查询" to "输入个人主页链接、数字贴吧 ID 或用户名，也可以打开本地 CSV。"
    }
    FrostedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 42.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                color = NeonColors.InkSoft
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = hint,
                fontSize = 12.5.sp,
                color = NeonColors.Muted
            )
        }
    }
}

@Composable
private fun StatusFooter(state: DeskUiState) {
    val dotColor = when (state.statusTone) {
        StatusTone.READY, StatusTone.SUCCESS -> NeonColors.Emerald
        StatusTone.BUSY -> NeonColors.Brand
        StatusTone.WARN -> NeonColors.Amber
        StatusTone.ERROR -> NeonColors.Rose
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
private fun PillTag(text: String, fg: Color, bg: Color, border: Color) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(bg)
            .border(1.dp, border, CircleShape)
            .padding(horizontal = 7.dp, vertical = 2.dp)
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplyDetailSheet(
    reply: ReplyRecord,
    inThread: Boolean,
    onDismiss: () -> Unit,
    onCopyContent: (String) -> Unit,
    onCopyLink: (ReplyRecord) -> Unit,
    onOpenInApp: (ReplyRecord) -> Unit,
    onOpenInBrowser: (ReplyRecord) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val hasValidLink = Reports.isPublicTiebaLink(reply.url)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = NeonColors.SurfaceSolid
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = reply.displayForum,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.Ink
                )
                PillTag(
                    text = if (reply.hasGrade) "Lv.${reply.level}" else "等级缺失",
                    fg = if (reply.hasGrade) NeonColors.Emerald else NeonColors.Amber,
                    bg = if (reply.hasGrade) NeonColors.EmeraldTint else NeonColors.AmberTint,
                    border = if (reply.hasGrade) NeonColors.EmeraldBorder else NeonColors.AmberBorder
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "${reply.time}  ·  ${reply.type}  ·  ${reply.author}",
                fontSize = 12.5.sp,
                color = NeonColors.Muted
            )
            if (reply.title.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = if (reply.isThread) reply.title else "原帖标题：${reply.title}",
                    fontSize = 12.5.sp,
                    color = NeonColors.InkSoft
                )
            }
            if (reply.levelSource.isNotBlank()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = reply.levelSource,
                    fontSize = 11.5.sp,
                    color = NeonColors.Faint
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(210.dp),
                shape = RoundedCornerShape(12.dp),
                color = NeonColors.SurfaceAlt,
                border = BorderStroke(1.dp, NeonColors.Border)
            ) {
                SelectionContainer {
                    Text(
                        text = reply.content.ifBlank { "（无文本内容）" },
                        fontSize = 14.5.sp,
                        lineHeight = 22.sp,
                        color = NeonColors.Ink,
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Button(
                    onClick = { onOpenInApp(reply) },
                    enabled = hasValidLink,
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Brand),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("贴吧 App 打开", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { onOpenInBrowser(reply) },
                    enabled = hasValidLink,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("浏览器看主帖", maxLines = 1, softWrap = false)
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = { onCopyContent(reply.content) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("复制正文", maxLines = 1, softWrap = false)
                }
                OutlinedButton(
                    onClick = { onCopyLink(reply) },
                    enabled = hasValidLink,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (inThread) "复制回复链接" else "复制主帖链接", maxLines = 1, softWrap = false)
                }
            }
            Spacer(modifier = Modifier.height(14.dp))
        }
    }
}

@Composable
private fun FreeNoticeBanner(
    onOpenRepo: () -> Unit,
    onCopyRepo: () -> Unit,
    onDismiss: () -> Unit
) {
    FrostedCard(
        shape = RoundedCornerShape(12.dp),
        accentTint = true
    ) {
        Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.Campaign,
                        contentDescription = null,
                        tint = NeonColors.BrandText,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "完全免费开源 · 谨防倒卖受骗",
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold,
                        color = NeonColors.BrandText
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(22.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "收起公告",
                        tint = NeonColors.Muted,
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "本软件完全免费开源，付费购买请立即退款举报；仅限公开数据学习与个人备份，严禁用于开盒、人肉、网暴等任何违法行为。",
                fontSize = 11.5.sp,
                lineHeight = 16.sp,
                color = NeonColors.InkSoft
            )
            Spacer(modifier = Modifier.height(5.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = REPO_URL,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = NeonColors.BrandText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .clickable(onClick = onOpenRepo)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "复制",
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Bold,
                    color = NeonColors.BrandText,
                    modifier = Modifier.clickable(onClick = onCopyRepo)
                )
            }
        }
    }
}

@Composable
private fun FreeNoticeDialog(
    onOpenRepo: () -> Unit,
    onCopyRepo: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = NeonColors.SurfaceSolid,
        icon = {
            Icon(
                imageVector = Icons.Rounded.Campaign,
                contentDescription = null,
                tint = NeonColors.BrandText,
                modifier = Modifier.size(28.dp)
            )
        },
        title = {
            Text(
                text = "免费开源与合规使用公告",
                fontWeight = FontWeight.Bold,
                color = NeonColors.Ink
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                Text(
                    text = "1. 完全免费开源 · 谨防倒卖受骗\n本软件「贴吧氖猫工具箱（回复查询 + 一键签到）」为完全免费开源项目，绝不以任何形式收费。如您是在闲鱼、淘宝、社交平台或群聊中花钱购买获得的，请立即申请退款并举报倒卖者！",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = NeonColors.InkSoft
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = NeonColors.BrandTint,
                    border = BorderStroke(1.dp, NeonColors.BrandBorder),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenRepo)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("唯一官方 GitHub 开源地址（点击前往）：", fontSize = 11.sp, color = NeonColors.Muted)
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(REPO_URL, fontSize = 12.5.sp, fontWeight = FontWeight.Bold, color = NeonColors.Brand)
                    }
                }
                Text(
                    text = "2. 严禁违法行为与“开盒”\n本软件不支持且严禁用于任何违法违规行为，包括但不限于：人肉搜索、“开盒”、侵犯公民个人信息、网络暴力、挂人诽谤、恶意骚扰、批量数据倒卖或任何商业用途。",
                    fontSize = 12.5.sp,
                    lineHeight = 18.5.sp,
                    color = NeonColors.InkSoft
                )
                Text(
                    text = "3. Root 手机隐私泄露风险警示\n「回复查询」完全免登录；「一键签到」保存的百度 BDUSS/STOKEN 已使用 Android Keystore（AES-256-GCM）加密存于本机私有空间且仅直连百度官方域名。但请注意：已 Root 或装有不可信系统模块的手机上，恶意特权程序仍可能绕过沙盒或 Hook 内存窃取登录态，存在隐私与账号泄露风险，切勿在已 Root 设备上长期保存 BDUSS。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = NeonColors.Rose
                )
                Text(
                    text = "4. 技术边界与责任声明\n本工具仅用于技术学习、个人公开数据整理与本人账号日常签到，不提供绕过隐私设置、破解验证或突破平台访问限制的功能。使用本软件即表示您同意严格遵守相关法律法规及百度贴吧服务条款；一切因违规使用、设备安全问题或传播导出数据产生的法律责任均由使用者自行承担，与项目作者无关。",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = NeonColors.Muted
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = NeonColors.Brand),
                shape = RoundedCornerShape(8.dp)
            ) {
                Text("同意并继续使用")
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onCopyRepo) {
                    Text("复制链接", color = NeonColors.Brand)
                }
                TextButton(onClick = onOpenRepo) {
                    Text("访问 GitHub", color = NeonColors.Brand)
                }
            }
        }
    )
}

private fun queryFileName(context: Context, uri: Uri): String? {
    return try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    } catch (_: Exception) {
        null
    }
}
