package com.github.catlina.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.TokenKind
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/** 用户信息页路由。 */
@Composable
fun ProfileRoute(viewModel: AppViewModel, navController: NavHostController) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val activeAccount by viewModel.activeAccount.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { viewModel.loadProfile() }

    ProfileScreen(
        user = profile.data,
        permissions = permissions,
        tokenId = activeAccount?.id,
        tokenKind = activeAccount?.kind ?: TokenKind.UNKNOWN,
        loading = profile.loading,
        isRefreshing = profile.isRefreshing,
        error = profile.error,
        onBack = { navController.popBackStack() },
        onRefresh = { scope.launch { viewModel.loadProfile() } },
        onManageAccounts = { navController.navigate(Routes.ACCOUNTS) },
        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
        onOpenNotifications = { navController.navigate(Routes.NOTIFICATIONS) },
    )
}
