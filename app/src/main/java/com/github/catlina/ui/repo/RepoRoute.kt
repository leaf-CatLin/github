package com.github.catlina.ui.repo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.model.Repo
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.nav.Routes
import com.github.catlina.ui.common.UiState
import kotlinx.coroutines.launch

/** 仓库详情路由：进入时拉取 repo 元信息并展示功能入口。 */
@Composable
fun RepoRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repoName: String,
    onDenied: (Permission) -> Unit,
) {
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(UiState<Repo>()) }

    suspend fun load(silent: Boolean) {
        if (permissions.isDenied(Permission.REPO_READ)) {
            onDenied(Permission.REPO_READ)
            return
        }
        state = if (silent) state.withRefreshing() else state.withLoading()
        val result = viewModel.loadRepoDetail(owner, repoName)
        state = if (result != null) state.withData(result) else state.withError("无法加载仓库信息")
        // README 与贡献者跟随仓库首次加载（缓存优先）
        if (result != null && !silent) {
            viewModel.loadReadme(
                owner = owner,
                repo = repoName,
                branch = result.defaultBranch,
                repoFullName = result.fullName,
            )
            viewModel.loadContributors(owner, repoName)
        }
    }

    LaunchedEffect("$owner/$repoName") { load(silent = false) }

    val readme by viewModel.readme.collectAsStateWithLifecycle()
    val contributors by viewModel.contributors.collectAsStateWithLifecycle()

    RepoDetailScreen(
        repo = state.data,
        permissions = permissions,
        loading = state.loading,
        isRefreshing = state.isRefreshing,
        error = state.error,
        readmeContent = readme.data,
        readmeLoading = readme.loading,
        readmeError = readme.error,
        contributors = contributors.data,
        contributorsLoading = contributors.loading,
        onBack = { navController.popBackStack() },
        onRefresh = {
            scope.launch {
                load(silent = true)
                state.data?.let { r ->
                    viewModel.loadReadme(
                        owner = owner,
                        repo = repoName,
                        branch = r.defaultBranch,
                        repoFullName = r.fullName,
                    )
                }
                viewModel.loadContributors(owner, repoName)
            }
        },
        onOpenCode = {
            val branch = state.data?.defaultBranch ?: "main"
            navController.navigate(Routes.tree(owner, repoName, branch))
        },
        onOpenBranches = { navController.navigate(Routes.branches(owner, repoName)) },
        onOpenIssues = {
            if (permissions.isDenied(Permission.ISSUE_READ)) onDenied(Permission.ISSUE_READ)
            else navController.navigate(Routes.issues(owner, repoName))
        },
        onOpenPulls = {
            if (permissions.isDenied(Permission.PR_READ)) onDenied(Permission.PR_READ)
            else navController.navigate(Routes.pulls(owner, repoName))
        },
        onOpenRepo = { o, r -> navController.navigate(Routes.repo(o, r)) },
        onOpenUser = { login -> navController.navigate(Routes.user(login)) },
        onOpenContributors = { navController.navigate(Routes.contributors(owner, repoName)) },
        onDenied = onDenied,
    )
}
