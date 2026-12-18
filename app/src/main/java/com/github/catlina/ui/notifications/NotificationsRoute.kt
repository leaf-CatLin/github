package com.github.catlina.ui.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.AppBottomBar
import com.github.catlina.ui.nav.Routes

/** 通知（收件箱）路由。 */
@Composable
fun NotificationsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
    onOpenMenu: () -> Unit = {},
) {
    val notifications by viewModel.notifications.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (permissions.isDenied(Permission.NOTIFICATION_READ)) {
            onDenied(Permission.NOTIFICATION_READ)
            return@LaunchedEffect
        }
        viewModel.loadNotifications()
    }

    // 停留页面时每 60s 拉一次当前页面，有差异才更新
    PollRefresh { viewModel.loadNotifications(forceRefresh = true, silent = true) }

    NotificationsScreen(
        notifications = notifications.data,
        loading = notifications.loading,
        isRefreshing = notifications.isRefreshing,
        error = notifications.error,
        noPermission = notifications.noPermission,
        onOpenMenu = onOpenMenu,
        onRefresh = { viewModel.loadNotifications(forceRefresh = true) },
        bottomBar = { AppBottomBar(viewModel, navController, Routes.NOTIFICATIONS) },
    )
}
