package com.github.catlina.ui.repos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/**
 * 分支列表路由。
 *
 * 选中分支后进入该分支的文件树根目录：[Routes.tree]。
 */
@Composable
fun BranchesRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    onDenied: (Permission) -> Unit,
) {
    val branches by viewModel.branches.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(owner, repo) {
        if (permissions.isDenied(Permission.REPO_READ)) {
            onDenied(Permission.REPO_READ)
            return@LaunchedEffect
        }
        viewModel.loadBranches(owner, repo)
    }

    // 停留页面时每 60s 拉一次当前页面，有差异才更新
    PollRefresh { viewModel.loadBranches(owner, repo, force = true) }

    BranchScreen(
        repoFullName = "$owner/$repo",
        branches = branches.data,
        currentBranch = null,
        loading = branches.loading,
        isRefreshing = branches.isRefreshing,
        error = branches.error,
        onBack = { navController.popBackStack() },
        onRefresh = { scope.launch { viewModel.loadBranches(owner, repo, force = true) } },
        onSelect = { selected ->
            navController.navigate(Routes.tree(owner, repo, selected)) {
                popUpTo(Routes.BRANCHES) { inclusive = true }
            }
        },
    )
}
