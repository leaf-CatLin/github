package com.github.catlina.ui.repos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.nav.Routes

/** 「我的仓库」列表路由。 */
@Composable
fun ReposRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
) {
    val repos by viewModel.repos.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadRepos() }

    RepoListScreen(
        repos = repos.data,
        loading = repos.loading,
        isRefreshing = repos.isRefreshing,
        error = repos.error,
        title = "我的仓库",
        onRefresh = { viewModel.loadRepos() },
        onOpenRepo = { repo ->
            if (permissions.isDenied(Permission.REPO_READ)) {
                onDenied(Permission.REPO_READ)
            } else {
                navController.navigate(Routes.repo(repo.ownerLogin, repo.repoName))
            }
        },
        onOpenSearch = {
            if (permissions.isDenied(Permission.SEARCH)) {
                onDenied(Permission.SEARCH)
            } else {
                navController.navigate(Routes.SEARCH)
            }
        },
        onOpenProfile = { navController.navigate(Routes.PROFILE) },
        onOpenMenu = { navController.navigate(Routes.ACCOUNTS) },
        // 需求①：无 STAR_READ 权限时隐藏「我 Star 的仓库」入口
        showStarredEntry = !permissions.isDenied(Permission.STAR_READ),
        onOpenStarred = {
            if (permissions.isDenied(Permission.STAR_READ)) {
                onDenied(Permission.STAR_READ)
            } else {
                navController.navigate(Routes.STARRED)
            }
        },
    )
}

/** Starred 列表路由。 */
@Composable
fun StarredRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
) {
    val starred by viewModel.starred.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (permissions.isDenied(Permission.STAR_READ)) {
            onDenied(Permission.STAR_READ)
        } else {
            viewModel.loadStarred()
        }
    }

    RepoListScreen(
        repos = starred.data,
        loading = starred.loading,
        isRefreshing = starred.isRefreshing,
        error = starred.error,
        title = "我 Star 的仓库",
        onRefresh = { viewModel.loadStarred() },
        onOpenRepo = { repo -> navController.navigate(Routes.repo(repo.ownerLogin, repo.repoName)) },
        onOpenSearch = { navController.navigate(Routes.SEARCH) },
        onOpenProfile = { navController.navigate(Routes.PROFILE) },
        onOpenMenu = { navController.popBackStack() },
        showStarredEntry = false,
    )
}
