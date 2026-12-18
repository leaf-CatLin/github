package com.github.catlina.ui.repos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.model.Issue
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.AppBottomBar
import com.github.catlina.ui.nav.Routes
import com.github.catlina.ui.nav.navigateTopLevel

/** 「我的仓库」列表路由（首页：内嵌搜索 + 侧边抽屉 + 底部导航）。 */
@Composable
fun ReposRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onDenied: (Permission) -> Unit,
    onOpenMenu: () -> Unit = {},
) {
    val repos by viewModel.repos.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val search by viewModel.search.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) { viewModel.loadRepos() }
    // 停留页面时每 60s 拉一次当前页面，与现有数据对比，有差异才增量更新
    PollRefresh { viewModel.loadRepos(silent = true, force = true) }

    RepoListScreen(
        repos = repos.data,
        loading = repos.loading,
        isRefreshing = repos.isRefreshing,
        error = repos.error,
        title = "我的仓库",
        onRefresh = { viewModel.loadRepos(force = true) },
        onOpenRepo = { repo ->
            if (permissions.isDenied(Permission.REPO_READ)) {
                onDenied(Permission.REPO_READ)
            } else {
                navController.navigate(Routes.repo(repo.ownerLogin, repo.repoName))
            }
        },
        onOpenMenu = onOpenMenu,
        menuIsBack = false,
        // 需求①：无 STAR_READ 权限时隐藏「我 Star 的仓库」入口
        showStarredEntry = !permissions.isDenied(Permission.STAR_READ),
        onOpenStarred = {
            if (permissions.isDenied(Permission.STAR_READ)) {
                onDenied(Permission.STAR_READ)
            } else {
                navController.navigate(Routes.STARRED)
            }
        },
        search = search,
        onSearchQuery = { viewModel.setSearchQueryAuto(it) },
        onSearchKind = {
            viewModel.setSearchKind(it)
            if (search.query.isNotBlank()) {
                if (permissions.isDenied(Permission.SEARCH)) onDenied(Permission.SEARCH)
                else viewModel.runSearch()
            }
        },
        onSearchSubmit = {
            if (permissions.isDenied(Permission.SEARCH)) onDenied(Permission.SEARCH)
            else viewModel.runSearch()
        },
        onOpenIssue = { issue -> openIssueOrPr(navController, issue) },
        onOpenUser = { user -> navController.navigate(Routes.user(user.login)) },
        bottomBar = { AppBottomBar(viewModel, navController, Routes.REPOS) },
    )
}

/** 搜索结果里的 Issue / PR → 详情页（从 repository_url / html_url 解析 owner/repo）。 */
private fun openIssueOrPr(navController: NavHostController, issue: Issue) {
    val pair = issueRepo(issue) ?: return
    val (owner, repo) = pair
    if (issue.isPullRequest) {
        navController.navigate(Routes.prDetail(owner, repo, issue.number))
    } else {
        navController.navigate(Routes.issueDetail(owner, repo, issue.number))
    }
}

private fun issueRepo(issue: Issue): Pair<String, String>? {
    val full = issue.repositoryFullName
    if (full.contains('/')) {
        return full.substringBefore('/') to full.substringAfter('/')
    }
    val url = issue.htmlUrl ?: return null
    val parts = url.removePrefix("https://github.com/").split('/').filter { it.isNotBlank() }
    return if (parts.size >= 2) parts[0] to parts[1] else null
}

/** Starred 列表路由（由抽屉 / 首页入口进入，返回箭头）。 */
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
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadStarred(silent = true, force = true) }

    RepoListScreen(
        repos = starred.data,
        loading = starred.loading,
        isRefreshing = starred.isRefreshing,
        error = starred.error,
        title = "我 Star 的仓库",
        onRefresh = { viewModel.loadStarred(force = true) },
        onOpenRepo = { repo -> navController.navigate(Routes.repo(repo.ownerLogin, repo.repoName)) },
        onOpenMenu = { navController.popBackStack() },
        menuIsBack = true,
        showStarredEntry = false,
    )
}
