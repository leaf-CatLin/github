package com.github.catlina.ui.nav

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.common.UserAvatar
import kotlinx.coroutines.launch

/** 底部导航项（顶层页面）。 */
private data class BottomItem(val route: String, val label: String, val icon: String)

private val bottomItems = listOf(
    BottomItem(Routes.REPOS, "仓库", "repo"),
    BottomItem(Routes.MY_ISSUES, "议题", "issue-opened"),
    BottomItem(Routes.MY_PULLS, "PR", "git-pull-request"),
    BottomItem(Routes.NOTIFICATIONS, "收件箱", "inbox"),
)

/** 顶层页面跳转：弹回起始页、保留各页状态（底部导航 / 抽屉共用）。 */
fun navigateTopLevel(navController: NavHostController, route: String) {
    navController.navigate(route) {
        popUpTo(Routes.REPOS) {
            saveState = true
            inclusive = false
        }
        launchSingleTop = true
        restoreState = true
    }
}

/**
 * 底部导航栏：「仓库 / 议题 / PR / 收件箱 / 我的」。
 * 「我的」用当前用户头像作为图标，不展示文字（V3 需求）。
 */
@Composable
fun AppBottomBar(viewModel: AppViewModel, navController: NavHostController, currentRoute: String?) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    NavigationBar {
        bottomItems.forEach { item ->
            NavigationBarItem(
                selected = currentRoute == item.route,
                onClick = { navigateTopLevel(navController, item.route) },
                icon = { SvgIcon(name = item.icon, contentDescription = item.label, size = 24.dp) },
                label = { Text(item.label) },
            )
        }
        NavigationBarItem(
            selected = currentRoute == Routes.PROFILE,
            onClick = { navigateTopLevel(navController, Routes.PROFILE) },
            icon = {
                UserAvatar(
                    avatarUrl = profile.data?.avatarUrl,
                    name = profile.data?.login ?: "我",
                    size = 26.dp,
                )
            },
            label = null,
            alwaysShowLabel = false,
        )
    }
}

/**
 * 侧边抽屉外壳（V3：菜单改为侧边弹出栏，不再跳「账号管理」页面）。
 * 顶层页面用本组件包裹，[content] 收到「打开抽屉」回调给顶栏菜单按钮。
 */
@Composable
fun DrawerScaffold(
    viewModel: AppViewModel,
    navController: NavHostController,
    currentRoute: String,
    content: @Composable (onOpenMenu: () -> Unit) -> Unit,
) {
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val openMenu: () -> Unit = { scope.launch { drawerState.open() } }
    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = true,
        drawerContent = {
            ModalDrawerSheet {
                DrawerContent(viewModel, navController, currentRoute) {
                    scope.launch { drawerState.close() }
                }
            }
        },
    ) {
        content(openMenu)
    }
}

@Composable
private fun DrawerContent(
    viewModel: AppViewModel,
    navController: NavHostController,
    currentRoute: String,
    onClose: () -> Unit,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val user = profile.data
    Column(modifier = Modifier.fillMaxHeight().verticalScroll(rememberScrollState())) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(avatarUrl = user?.avatarUrl, name = user?.login ?: "?", size = 48.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user?.name?.takeIf { it.isNotBlank() } ?: user?.login ?: "未登录",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MetaText("@" + (user?.login ?: "?"))
            }
        }
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        val primaryEntries = listOf(
            Triple(Routes.REPOS, "我的仓库列表", "repo"),
            Triple(Routes.MY_ISSUES, "议题 Issue", "issue-opened"),
            Triple(Routes.MY_PULLS, "拉取请求 PR", "git-pull-request"),
            Triple(Routes.NOTIFICATIONS, "收件箱", "inbox"),
        )
        primaryEntries.forEach { (route, label, icon) ->
            DrawerItem(icon = icon, label = label, selected = currentRoute == route) {
                onClose()
                navigateTopLevel(navController, route)
            }
        }

        Spacer(Modifier.height(8.dp))
        HorizontalDivider()
        Spacer(Modifier.height(8.dp))

        val secondaryEntries = listOf(
            Triple(Routes.STARRED, "我 Star 的仓库", "star"),
            Triple(Routes.PROFILE, "我的", "person"),
            Triple(Routes.SETTINGS, "设置", "gear"),
            Triple(Routes.ACCOUNTS, "账号管理", "people"),
        )
        secondaryEntries.forEach { (route, label, icon) ->
            DrawerItem(icon = icon, label = label, selected = currentRoute == route) {
                onClose()
                when (route) {
                    Routes.PROFILE -> navigateTopLevel(navController, Routes.PROFILE)
                    else -> navController.navigate(route)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DrawerItem(icon: String, label: String, selected: Boolean, onClick: () -> Unit) {
    NavigationDrawerItem(
        label = { Text(label) },
        selected = selected,
        onClick = onClick,
        icon = { SvgIcon(name = icon, contentDescription = null, size = 20.dp) },
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}
