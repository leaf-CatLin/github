package com.github.catlina.ui.profile

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.TokenKind
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.AppBottomBar
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/** 「我的」页路由（底部导航 + 抽屉 + 个人介绍 README + 编辑资料）。 */
@Composable
fun ProfileRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onOpenMenu: () -> Unit = {},
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val activeAccount by viewModel.activeAccount.collectAsStateWithLifecycle()
    val readme by viewModel.profileReadme.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { viewModel.loadProfile() }
    val login = profile.data?.login
    LaunchedEffect(login) {
        if (!login.isNullOrBlank()) viewModel.loadProfileReadme(login)
    }
    // 停留页面时每 60s 拉一次当前页面（资料 + 个人介绍），有差异才更新
    PollRefresh {
        viewModel.loadProfile(silent = true, force = true)
        login?.let { viewModel.loadProfileReadme(it, force = true, silent = true) }
    }

    ProfileScreen(
        user = profile.data,
        permissions = permissions,
        tokenId = activeAccount?.id,
        tokenKind = activeAccount?.kind ?: TokenKind.UNKNOWN,
        loading = profile.loading,
        isRefreshing = profile.isRefreshing,
        error = profile.error,
        profileReadme = readme.data,
        profileReadmeLoading = readme.loading,
        onOpenMenu = onOpenMenu,
        onRefresh = {
            scope.launch {
                viewModel.loadProfile(force = true)
                login?.let { viewModel.loadProfileReadme(it, force = true) }
            }
        },
        onEditProfile = { navController.navigate(Routes.PROFILE_EDIT) },
        bottomBar = { AppBottomBar(viewModel, navController, Routes.PROFILE) },
    )
}
