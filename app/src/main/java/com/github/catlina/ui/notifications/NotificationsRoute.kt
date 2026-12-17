package com.github.catlina.ui.notifications

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel

/** 通知列表路由。 */
@Composable
fun NotificationsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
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

    NotificationsScreen(
        notifications = notifications.data,
        loading = notifications.loading,
        isRefreshing = notifications.isRefreshing,
        error = notifications.error,
        noPermission = notifications.noPermission,
        onBack = { navController.popBackStack() },
        onRefresh = { viewModel.loadNotifications(forceRefresh = true) },
    )
}
