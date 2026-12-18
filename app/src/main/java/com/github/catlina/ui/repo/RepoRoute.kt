package com.github.catlina.ui.repo

import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.model.Repo
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.common.UiState
import com.github.catlina.ui.nav.Routes
import kotlinx.coroutines.launch

/**
 * 仓库详情路由：进入时拉取 repo 元信息并展示功能入口。
 * V3：Star / Watch 状态与切换、Fork、owner 可见的仓库设置入口。
 *
 * 缓存刷新策略：打开页面时 60s 内复用缓存（不请求）；停留期间每 60s 轮询当前页面，
 * 与现有数据对比，有差异才更新；下拉手动刷新强制重拉。
 */
@Composable
fun RepoRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repoName: String,
    onDenied: (Permission) -> Unit,
) {
    val context = LocalContext.current
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(UiState<Repo>()) }

    suspend fun load(silent: Boolean, force: Boolean = false) {
        if (permissions.isDenied(Permission.REPO_READ)) {
            onDenied(Permission.REPO_READ)
            return
        }
        if (!silent && state.data == null) state = state.withLoading()
        // 打开页面（force=false）：60s 内直接复用缓存；轮询 / 手动刷新（force=true）强制拉取
        val result = viewModel.loadRepoDetail(owner, repoName, force)
        if (result != null) {
            state = if (state.data != result) {
                state.withData(result)
            } else {
                state.copy(loading = false, isRefreshing = false, error = null, noPermission = false)
            }
            // README / 贡献者 / Star·Watch 状态同样遵循 60s TTL（force 时强制刷新并对比合并）
            viewModel.loadReadme(owner, repoName, result.defaultBranch, result.fullName, force = force)
            viewModel.loadContributors(owner, repoName, force = force)
            viewModel.loadRepoActions(owner, repoName, force = force)
        } else if (state.data == null) {
            state = state.withError("无法加载仓库信息")
        } else {
            state = state.copy(loading = false, isRefreshing = false)
        }
    }

    LaunchedEffect("$owner/$repoName") { load(silent = false) }
    // 停留页面时每 60s 拉一次当前仓库内容，与现有数据对比，有差异才增量更新
    PollRefresh {
        scope.launch { load(silent = true, force = true) }
    }

    val readme by viewModel.readme.collectAsStateWithLifecycle()
    val contributors by viewModel.contributors.collectAsStateWithLifecycle()
    val starred by viewModel.repoStarred.collectAsStateWithLifecycle()
    val watching by viewModel.repoWatching.collectAsStateWithLifecycle()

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
        starred = starred,
        watching = watching,
        onToggleStar = {
            if (permissions.isDenied(Permission.STAR_READ)) {
                onDenied(Permission.STAR_READ)
            } else {
                val target = starred != true
                viewModel.toggleStar(owner, repoName, target) { err ->
                    if (err == null) {
                        state = state.data?.let { r ->
                            state.withData(
                                r.copy(stargazersCount = (r.stargazersCount + if (target) 1 else -1).coerceAtLeast(0)),
                            )
                        } ?: state
                        Toast.makeText(context, if (target) "已 Star" else "已取消 Star", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        onToggleWatch = {
            if (permissions.isDenied(Permission.REPO_READ)) {
                onDenied(Permission.REPO_READ)
            } else {
                val target = watching != true
                viewModel.toggleWatch(owner, repoName, target) { err ->
                    if (err == null) {
                        Toast.makeText(context, if (target) "已 Watch" else "已取消 Watch", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        onFork = {
            if (permissions.isDenied(Permission.REPO_READ)) {
                onDenied(Permission.REPO_READ)
            } else {
                viewModel.forkRepo(owner, repoName) { forked, err ->
                    if (forked != null) {
                        state = state.data?.let { r ->
                            state.withData(r.copy(forksCount = r.forksCount + 1))
                        } ?: state
                        Toast.makeText(context, "已 Fork 到 ${forked.fullName}", Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(context, err ?: "Fork 失败", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        },
        // 仓库设置（重命名 / 可见性 / 归档 / 删除）仅 owner 显示入口
        onOpenRepoSettings = if (state.data?.ownerLogin != null && state.data?.ownerLogin == profile.data?.login) {
            { navController.navigate(Routes.repoSettings(owner, repoName)) }
        } else {
            null
        },
        onBack = { navController.popBackStack() },
        onRefresh = {
            // 用户手动刷新：强制重拉
            scope.launch { load(silent = true, force = true) }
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
