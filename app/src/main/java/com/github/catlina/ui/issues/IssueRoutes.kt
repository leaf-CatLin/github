package com.github.catlina.ui.issues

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
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/** Issue 列表路由。 */
@Composable
fun IssuesRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    onDenied: (Permission) -> Unit,
) {
    val issues by viewModel.issues.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repoFullName = "$owner/$repo"
    var state by remember { mutableStateOf("open") }

    LaunchedEffect(repoFullName, state) {
        if (permissions.isDenied(Permission.ISSUE_READ)) {
            onDenied(Permission.ISSUE_READ)
            return@LaunchedEffect
        }
        viewModel.loadIssues(owner, repo, repoFullName, state)
    }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadIssues(owner, repo, repoFullName, state, silent = true, forceRefresh = true) }

    IssueListScreen(
        repoFullName = repoFullName,
        state = state,
        issues = issues.data,
        loading = issues.loading,
        isRefreshing = issues.isRefreshing,
        error = issues.error,
        onBack = { navController.popBackStack() },
        onStateChange = { state = it },
        onRefresh = { scope.launch { viewModel.loadIssues(owner, repo, repoFullName, state, forceRefresh = true) } },
        onOpen = { issue ->
            navController.navigate(Routes.issueDetail(owner, repo, issue.number))
        },
        // 需求①：无 ISSUE_WRITE 权限时隐藏「提交 Issue」入口
        onCreate = if (!permissions.isDenied(Permission.ISSUE_WRITE)) {
            { navController.navigate(Routes.issueCreate(owner, repo)) }
        } else {
            null
        },
    )
}

/** Pull 列表路由。 */
@Composable
fun PullsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    onDenied: (Permission) -> Unit,
) {
    val pulls by viewModel.pullList.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repoFullName = "$owner/$repo"
    var state by remember { mutableStateOf("open") }

    LaunchedEffect(repoFullName, state) {
        if (permissions.isDenied(Permission.PR_READ)) {
            onDenied(Permission.PR_READ)
            return@LaunchedEffect
        }
        viewModel.loadPulls(owner, repo, repoFullName, state)
    }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadPulls(owner, repo, repoFullName, state, silent = true, forceRefresh = true) }

    com.github.catlina.ui.pulls.PullListScreen(
        repoFullName = repoFullName,
        state = state,
        pulls = pulls.data,
        loading = pulls.loading,
        isRefreshing = pulls.isRefreshing,
        error = pulls.error,
        onBack = { navController.popBackStack() },
        onStateChange = { state = it },
        onRefresh = { scope.launch { viewModel.loadPulls(owner, repo, repoFullName, state, forceRefresh = true) } },
        onOpen = { pr -> navController.navigate(Routes.prDetail(owner, repo, pr.number)) },
        // 需求①：无 PR_WRITE 权限时隐藏「提交 PR」入口
        onCreate = if (!permissions.isDenied(Permission.PR_WRITE)) {
            { navController.navigate(Routes.prCreate(owner, repo)) }
        } else {
            null
        },
    )
}
