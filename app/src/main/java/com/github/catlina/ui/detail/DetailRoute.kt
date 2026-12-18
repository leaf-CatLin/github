package com.github.catlina.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import kotlinx.coroutines.launch

/** Issue / PR 详情路由。 */
@Composable
fun DetailRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    number: Int,
    isPull: Boolean,
    onDenied: (Permission) -> Unit,
) {
    val detail by viewModel.detail.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val repoFullName = "$owner/$repo"
    val required = if (isPull) Permission.PR_READ else Permission.ISSUE_READ

    LaunchedEffect(repoFullName, number, isPull) {
        if (permissions.isDenied(required)) {
            onDenied(required)
            return@LaunchedEffect
        }
        if (isPull) {
            viewModel.loadPullDetail(owner, repo, repoFullName, number)
        } else {
            viewModel.loadIssueDetail(owner, repo, repoFullName, number)
        }
    }

    // 停留页面时每 60s 拉一次当前详情，与现有数据对比后有差异才更新
    PollRefresh {
        if (isPull) {
            viewModel.loadPullDetail(owner, repo, repoFullName, number, force = true)
        } else {
            viewModel.loadIssueDetail(owner, repo, repoFullName, number, force = true)
        }
    }

    DetailScreen(
        isPull = isPull,
        repoFullName = repoFullName,
        issue = detail.data?.issue,
        pull = detail.data?.pull,
        comments = detail.data?.comments.orEmpty(),
        loading = detail.loading,
        isRefreshing = detail.isRefreshing,
        error = detail.error,
        onBack = {
            viewModel.clearDetail()
            navController.popBackStack()
        },
        onRefresh = {
            scope.launch {
                if (isPull) {
                    viewModel.loadPullDetail(owner, repo, repoFullName, number, force = true)
                } else {
                    viewModel.loadIssueDetail(owner, repo, repoFullName, number, force = true)
                }
            }
        },
    )
}
