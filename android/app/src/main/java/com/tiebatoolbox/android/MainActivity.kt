package com.tiebatoolbox.android

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ManageSearch
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.GifBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.bili.ui.BiliExpApp
import com.tiebatoolbox.android.bili.ui.BiliViewModel
import com.tiebatoolbox.android.desk.ui.DeskViewModel
import com.tiebatoolbox.android.desk.ui.NeonCatTheme
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.desk.ui.TiebaDeskApp
import com.tiebatoolbox.android.experience.ExperienceScreen
import com.tiebatoolbox.android.experience.ExperienceViewModel
import com.tiebatoolbox.android.sign.ui.SignColors
import com.tiebatoolbox.android.sign.ui.SignViewModel
import com.tiebatoolbox.android.sign.ui.TiebaAutoSignApp
import com.tiebatoolbox.android.theme.FrostedBackdrop
import com.tiebatoolbox.android.theme.FrostedBar
import com.tiebatoolbox.android.theme.FrostedThemeState
import com.tiebatoolbox.android.theme.ThemeSettingsSheet
import com.tiebatoolbox.android.xgif.ui.XGifApp
import com.tiebatoolbox.android.xgif.ui.XGifViewModel
import com.tiebatoolbox.android.xgif.ui.XWebLoginOverlay

enum class ToolboxTab { DESK, SIGN, EXPERIENCE, BILI, XGIF }

private val BiliNavPink = Color(0xFFFB7299)
private val XGifNavBlue = Color(0xFF1D9BF0)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FrostedThemeState.ensureLoaded(this)
        enableEdgeToEdge()
        setContent {
            val isDark = FrostedThemeState.config.isDark
            val view = LocalView.current
            if (!view.isInEditMode) {
                SideEffect {
                    val window = (view.context as? Activity)?.window ?: return@SideEffect
                    val ctrl = WindowCompat.getInsetsController(window, view)
                    ctrl.isAppearanceLightStatusBars = !isDark
                    ctrl.isAppearanceLightNavigationBars = !isDark
                }
            }
            NeonCatTheme {
                TiebaToolboxApp()
            }
        }
    }
}

@Composable
fun TiebaToolboxApp(
    deskVm: DeskViewModel = viewModel(),
    signVm: SignViewModel = viewModel(),
    expVm: ExperienceViewModel = viewModel(),
    biliVm: BiliViewModel = viewModel(),
    xgifVm: XGifViewModel = viewModel()
) {
    var activeTab by rememberSaveable { mutableStateOf(ToolboxTab.DESK) }
    var showThemeSheet by remember { mutableStateOf(false) }
    var showXWebLogin by remember { mutableStateOf(false) }
    var showXManualCookie by remember { mutableStateOf(false) }
    val signState by signVm.state.collectAsState()
    val context = LocalContext.current

    BackHandler(enabled = activeTab != ToolboxTab.DESK && !showThemeSheet && !showXWebLogin) {
        activeTab = ToolboxTab.DESK
    }

    FrostedBackdrop(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = Color.Transparent,
            bottomBar = {
                FrostedBar {
                    Column {
                        HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
                        NavigationBar(
                            containerColor = Color.Transparent,
                            tonalElevation = 0.dp
                        ) {
                            NavigationBarItem(
                                selected = activeTab == ToolboxTab.DESK,
                                onClick = { activeTab = ToolboxTab.DESK },
                                icon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ManageSearch,
                                        contentDescription = "回复查询"
                                    )
                                },
                                label = {
                                    Text(
                                        text = "回复查询",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (activeTab == ToolboxTab.DESK) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonColors.BrandText,
                                    selectedTextColor = NeonColors.BrandText,
                                    indicatorColor = NeonColors.BrandTint,
                                    unselectedIconColor = NeonColors.Muted,
                                    unselectedTextColor = NeonColors.Muted
                                )
                            )
                            NavigationBarItem(
                                selected = activeTab == ToolboxTab.SIGN,
                                onClick = { activeTab = ToolboxTab.SIGN },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "贴吧签到"
                                    )
                                },
                                label = {
                                    val suffix = if (signState.pendingCount > 0) "(${signState.pendingCount})" else ""
                                    Text(
                                        text = "贴吧签到$suffix",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (activeTab == ToolboxTab.SIGN) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = SignColors.EmeraldDark,
                                    selectedTextColor = SignColors.EmeraldDark,
                                    indicatorColor = SignColors.EmeraldTint,
                                    unselectedIconColor = NeonColors.Muted,
                                    unselectedTextColor = NeonColors.Muted
                                )
                            )
                            NavigationBarItem(
                                selected = activeTab == ToolboxTab.EXPERIENCE,
                                onClick = { activeTab = ToolboxTab.EXPERIENCE },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Forum,
                                        contentDescription = "贴吧经验"
                                    )
                                },
                                label = {
                                    Text(
                                        text = "贴吧经验",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (activeTab == ToolboxTab.EXPERIENCE) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = NeonColors.Amber,
                                    selectedTextColor = NeonColors.Amber,
                                    indicatorColor = NeonColors.AmberTint,
                                    unselectedIconColor = NeonColors.Muted,
                                    unselectedTextColor = NeonColors.Muted
                                )
                            )
                            NavigationBarItem(
                                selected = activeTab == ToolboxTab.BILI,
                                onClick = { activeTab = ToolboxTab.BILI },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Bolt,
                                        contentDescription = "B站经验"
                                    )
                                },
                                label = {
                                    Text(
                                        text = "B站经验",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (activeTab == ToolboxTab.BILI) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = BiliNavPink,
                                    selectedTextColor = BiliNavPink,
                                    indicatorColor = BiliNavPink.copy(alpha = 0.18f),
                                    unselectedIconColor = NeonColors.Muted,
                                    unselectedTextColor = NeonColors.Muted
                                )
                            )
                            NavigationBarItem(
                                selected = activeTab == ToolboxTab.XGIF,
                                onClick = { activeTab = ToolboxTab.XGIF },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Rounded.GifBox,
                                        contentDescription = "X动图"
                                    )
                                },
                                label = {
                                    Text(
                                        text = "X 动图",
                                        fontSize = 10.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (activeTab == ToolboxTab.XGIF) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = XGifNavBlue,
                                    selectedTextColor = XGifNavBlue,
                                    indicatorColor = XGifNavBlue.copy(alpha = 0.18f),
                                    unselectedIconColor = NeonColors.Muted,
                                    unselectedTextColor = NeonColors.Muted
                                )
                            )
                        }
                    }
                }
            }
        ) { outerPadding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(bottom = outerPadding.calculateBottomPadding())
            ) {
                when (activeTab) {
                    ToolboxTab.DESK -> TiebaDeskApp(
                        vm = deskVm,
                        onOpenThemeSettings = { showThemeSheet = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    ToolboxTab.SIGN -> TiebaAutoSignApp(
                        vm = signVm,
                        onOpenThemeSettings = { showThemeSheet = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    ToolboxTab.EXPERIENCE -> ExperienceScreen(
                        account = signState.activeAccount,
                        vm = expVm,
                        onOpenThemeSettings = { showThemeSheet = true },
                        onGoToSign = { activeTab = ToolboxTab.SIGN },
                        modifier = Modifier.fillMaxSize()
                    )
                    ToolboxTab.BILI -> BiliExpApp(
                        vm = biliVm,
                        onOpenThemeSettings = { showThemeSheet = true },
                        modifier = Modifier.fillMaxSize()
                    )
                    ToolboxTab.XGIF -> XGifApp(
                        vm = xgifVm,
                        showManualCookieDialog = showXManualCookie,
                        onOpenWebLogin = { showXWebLogin = true },
                        onOpenManualCookie = { showXManualCookie = true },
                        onDismissManualCookie = { showXManualCookie = false },
                        onOpenThemeSettings = { showThemeSheet = true },
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }

    if (showXWebLogin) {
        XWebLoginOverlay(
            onCredentialsCaptured = { authToken, ct0, proof ->
                showXWebLogin = false
                xgifVm.verifyAndSaveAccount(authToken, ct0, proof) { _, msg ->
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }
            },
            onSwitchToManual = {
                showXWebLogin = false
                showXManualCookie = true
            },
            onDismiss = { showXWebLogin = false }
        )
    }

    if (showThemeSheet) {
        ThemeSettingsSheet(onDismiss = { showThemeSheet = false })
    }
}
