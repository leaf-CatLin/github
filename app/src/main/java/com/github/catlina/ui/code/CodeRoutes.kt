package com.github.catlina.ui.code

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.model.GitTreeEntry
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.nav.Routes
import com.github.catlina.ui.repos.FileTreeScreen

/**
 * 文件树路由（Code 功能）。
 *
 * 数据来源：`GET /repos/{o}/{r}/git/trees/{branch}?recursive=1`，
 * 整棵树索引落盘到 `code/{branch}/.ghindex.json`（[com.github.catlina.data.cache.RepoCache.putBranchIndex]）。
 *
 * `recursive=1` 返回全量扁平路径，这里按 [path] 前缀聚合成「当前目录的直接子项」。
 */
@Composable
fun FileTreeRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    branch: String,
    path: String,
    onDenied: (Permission) -> Unit,
) {
    val tree by viewModel.fileTree.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val repoFullName = "$owner/$repo"

    LaunchedEffect(repoFullName, branch) {
        if (permissions.isDenied(Permission.REPO_READ)) {
            onDenied(Permission.REPO_READ)
            return@LaunchedEffect
        }
        viewModel.loadTree(owner, repo, branch, repoFullName)
    }

    // 停留页面时每 60s 拉一次当前页面，有差异才更新
    PollRefresh { viewModel.loadTree(owner, repo, branch, repoFullName, force = true) }

    val currentEntries: List<GitTreeEntry>? = tree.data?.let { all ->
        val prefix = if (path.isBlank()) "" else path.trimEnd('/') + "/"
        all.asSequence()
            .filter { it.path.startsWith(prefix) && it.path != path }
            .mapNotNull { entry ->
                val remainder = entry.path.removePrefix(prefix)
                if (remainder.isEmpty()) return@mapNotNull null
                val segment = remainder.substringBefore('/')
                if (remainder.contains('/')) {
                    // 深度更深 => 这是一个目录（用 tree 类型占位）
                    GitTreeEntry(
                        path = prefix + segment,
                        mode = "040000",
                        type = "tree",
                        sha = "",
                        size = null,
                    )
                } else {
                    entry.copy(path = prefix + segment)
                }
            }
            .distinctBy { it.path }
            .sortedWith(compareByDescending<GitTreeEntry> { it.isDir }.thenBy { it.name.lowercase() })
            .toList()
    }

    FileTreeScreen(
        repoFullName = repoFullName,
        branch = branch,
        currentPath = path,
        entries = currentEntries,
        loading = tree.loading,
        isRefreshing = tree.isRefreshing,
        error = tree.error,
        // 返回即退栈：上一级目录本来就在回退栈里，天然回到父目录
        onBack = { navController.popBackStack() },
        onRefresh = { viewModel.loadTree(owner, repo, branch, repoFullName, force = true) },
        onOpenDir = { entry -> navController.navigate(Routes.tree(owner, repo, branch, entry.path)) },
        onOpenFile = { entry -> navController.navigate(Routes.file(owner, repo, branch, entry.path)) },
    )
}

/** 单文件查看路由：内容优先读 `code/{branch}/<path>` 缓存，miss 后走 Contents API 并回写。 */
@Composable
fun CodeViewerRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
    branch: String,
    path: String,
    onDenied: (Permission) -> Unit,
) {
    val code by viewModel.code.collectAsStateWithLifecycle()
    val permissions by viewModel.permissions.collectAsStateWithLifecycle()
    val wrap by viewModel.codeWrap.collectAsStateWithLifecycle()
    val repoFullName = "$owner/$repo"

    LaunchedEffect(repoFullName, branch, path) {
        if (permissions.isDenied(Permission.REPO_READ)) {
            onDenied(Permission.REPO_READ)
            return@LaunchedEffect
        }
        viewModel.loadCode(owner, repo, branch, repoFullName, path)
    }

    // 停留页面时每 60s 拉一次当前文件，有差异才更新
    PollRefresh { viewModel.loadCode(owner, repo, branch, repoFullName, path, force = true) }

    CodeViewerScreen(
        repoFullName = repoFullName,
        branch = branch,
        filePath = path,
        content = code.data,
        loading = code.loading,
        error = code.error,
        wrap = wrap,
        onBack = { navController.popBackStack() },
    )
}
