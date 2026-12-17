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
    )
}
