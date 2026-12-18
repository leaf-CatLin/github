package com.github.catlina.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.model.Issue
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.nav.AppBottomBar
import com.github.catlina.ui.nav.Routes

/** 全局「议题」页：involves:@me 的 open Issue（侧边栏 / 底部导航入口）。 */
@Composable
fun MyIssuesRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onOpenMenu: () -> Unit,
) {
    val state by viewModel.myIssues.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadMyIssues() }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadMyIssues(force = true, silent = true) }
    MyIssuePullsScreen(
        title = "议题",
        emptyText = "没有与你相关的 open Issue",
        icon = "issue-opened",
        list = state.data,
        loading = state.loading,
        isRefreshing = state.isRefreshing,
        error = state.error,
        onRefresh = { viewModel.loadMyIssues(force = true) },
        onOpenMenu = onOpenMenu,
        onOpen = { issue ->
            val full = issue.repositoryFullName
            if (full.contains('/')) {
                navController.navigate(
                    Routes.issueDetail(full.substringBefore('/'), full.substringAfter('/'), issue.number),
                )
            }
        },
        bottomBar = { AppBottomBar(viewModel, navController, Routes.MY_ISSUES) },
    )
}

/** 全局「拉取请求」页：involves:@me 的 open PR。 */
@Composable
fun MyPullsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    onOpenMenu: () -> Unit,
) {
    val state by viewModel.myPulls.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { viewModel.loadMyPulls() }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadMyPulls(force = true, silent = true) }
    MyIssuePullsScreen(
        title = "拉取请求",
        emptyText = "没有与你相关的 open PR",
        icon = "git-pull-request",
        list = state.data,
        loading = state.loading,
        isRefreshing = state.isRefreshing,
        error = state.error,
        onRefresh = { viewModel.loadMyPulls(force = true) },
        onOpenMenu = onOpenMenu,
        onOpen = { pr ->
            val full = pr.repositoryFullName
            if (full.contains('/')) {
                navController.navigate(
                    Routes.prDetail(full.substringBefore('/'), full.substringAfter('/'), pr.number),
                )
            }
        },
        bottomBar = { AppBottomBar(viewModel, navController, Routes.MY_PULLS) },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MyIssuePullsScreen(
    title: String,
    emptyText: String,
    icon: String,
    list: List<Issue>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onOpenMenu: () -> Unit,
    onOpen: (Issue) -> Unit,
    bottomBar: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SvgIcon(name = icon, contentDescription = null, size = 20.dp)
                        Spacer(Modifier.padding(horizontal = 4.dp))
                        Text(title)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onOpenMenu) {
                        SvgIcon(name = "three-bars", contentDescription = "菜单")
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { inner ->
        RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.padding(inner)) {
            when {
                loading && list == null -> LoadingView()
                error != null && list == null -> ErrorView(error, onRetry = onRefresh)
                list.isNullOrEmpty() -> EmptyView(emptyText)
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(list, key = { it.id }) { issue ->
                        SearchIssueCard(issue = issue, onClick = { onOpen(issue) })
                    }
                }
            }
        }
    }
}

/** 跨仓库搜索结果卡片：仓库名 + #号 + 标题 + 作者/评论数。 */
@Composable
private fun SearchIssueCard(issue: Issue, onClick: () -> Unit) {
    val stateColor = when {
        issue.state == "open" -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.error
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(if (issue.state == "open") "Open" else "Closed", stateColor)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text(
                    text = issue.repositoryFullName.ifBlank { "-" } + " #" + issue.number,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = issue.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            MetaText("${issue.user?.login ?: "-"} · 评论 ${issue.comments}")
        }
    }
}
