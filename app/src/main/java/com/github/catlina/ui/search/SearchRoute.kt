package com.github.catlina.ui.search

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/** 搜索页路由（仓库 / Issue / 用户）。 */
@Composable
fun SearchRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
) {
    val state by viewModel.search.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        if (permissions.isDenied(Permission.SEARCH)) onDenied(Permission.SEARCH)
    }

    SearchScreen(
        query = state.query,
        kind = state.kind,
        repos = state.repos,
        issues = state.issues,
        users = state.users,
        loading = state.loading,
        isRefreshing = false,
        error = state.error,
        onBack = { navController.popBackStack() },
        onQueryChange = { viewModel.setSearchQuery(it) },
        onKindChange = { viewModel.setSearchKind(it) },
        onSearch = {
            if (permissions.isDenied(Permission.SEARCH)) onDenied(Permission.SEARCH)
            else viewModel.runSearch()
        },
        onRefresh = { scope.launch { viewModel.runSearch() } },
        onOpenRepo = { navController.navigate(Routes.repo(it.ownerLogin, it.repoName)) },
        onOpenIssue = { issue ->
            // 搜索结果里的 Issue 需要 owner/repo，从 htmlUrl 解析更稳妥
            val (owner, repo) = parseRepoFromIssueUrl(issue.htmlUrl)
            if (owner != null && repo != null) {
                navController.navigate(Routes.issueDetail(owner, repo, issue.number))
            }
        },
    )
}

/** 从 `https://github.com/{owner}/{repo}/issues/{n}` 解析 owner/repo。 */
private fun parseRepoFromIssueUrl(url: String?): Pair<String?, String?> {
    if (url.isNullOrBlank()) return null to null
    val parts = url.removePrefix("https://api.github.com/repos/")
        .removePrefix("https://github.com/")
        .split('/')
        .filter { it.isNotBlank() }
    return if (parts.size >= 2) parts[0] to parts[1] else null to null
}
