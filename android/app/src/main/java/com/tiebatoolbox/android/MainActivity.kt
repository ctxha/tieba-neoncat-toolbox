package com.tiebatoolbox.android

import android.os.Bundle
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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tiebatoolbox.android.desk.ui.DeskViewModel
import com.tiebatoolbox.android.desk.ui.NeonCatTheme
import com.tiebatoolbox.android.desk.ui.NeonColors
import com.tiebatoolbox.android.desk.ui.TiebaDeskApp
import com.tiebatoolbox.android.sign.ui.SignColors
import com.tiebatoolbox.android.sign.ui.SignViewModel
import com.tiebatoolbox.android.sign.ui.TiebaAutoSignApp

enum class ToolboxTab { DESK, SIGN }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            NeonCatTheme {
                TiebaToolboxApp()
            }
        }
    }
}

@Composable
fun TiebaToolboxApp(
    deskVm: DeskViewModel = viewModel(),
    signVm: SignViewModel = viewModel()
) {
    var activeTab by rememberSaveable { mutableStateOf(ToolboxTab.DESK) }
    val signState by signVm.state.collectAsState()

    BackHandler(enabled = activeTab == ToolboxTab.SIGN) {
        activeTab = ToolboxTab.DESK
    }

    Scaffold(
        containerColor = if (activeTab == ToolboxTab.DESK) NeonColors.Canvas else SignColors.Canvas,
        bottomBar = {
            Column {
                HorizontalDivider(color = NeonColors.Border, thickness = 1.dp)
                NavigationBar(
                    containerColor = NeonColors.Surface,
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
                                fontSize = 12.sp,
                                fontWeight = if (activeTab == ToolboxTab.DESK) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = NeonColors.Brand,
                            selectedTextColor = NeonColors.Brand,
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
                                contentDescription = "一键签到"
                            )
                        },
                        label = {
                            val suffix = if (signState.pendingCount > 0) " (${signState.pendingCount})" else ""
                            Text(
                                text = "一键签到$suffix",
                                fontSize = 12.sp,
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
                ToolboxTab.DESK -> TiebaDeskApp(vm = deskVm, modifier = Modifier.fillMaxSize())
                ToolboxTab.SIGN -> TiebaAutoSignApp(vm = signVm, modifier = Modifier.fillMaxSize())
            }
        }
    }
}
