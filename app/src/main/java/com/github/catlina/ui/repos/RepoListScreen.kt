package com.github.catlina.ui.repos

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.Repo
import com.github.catlina.data.model.UserInfo
import com.github.catlina.ui.SearchState
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LanguageDot
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.common.UserAvatar
import com.github.catlina.ui.issues.IssueRow
import com.github.catlina.ui.search.SearchKind

/**
 * 仓库列表（首页）。
 *
 * V3：
 * - 顶栏菜单图标打开侧边抽屉（[onOpenMenu]）；[menuIsBack] 为 true 时显示返回箭头（Starred 页用）。
 * - 首页内嵌搜索框（[search] 非空时显示）：输入即搜，结果直接展示在主页，不再跳独立搜索页。
 * - 底部导航栏由 [bottomBar] 提供（顶层页面用）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoListScreen(
    repos: List<Repo>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    title: String = "我的仓库",
    onRefresh: () -> Unit,
    onOpenRepo: (Repo) -> Unit,
    onOpenMenu: () -> Unit,
    menuIsBack: Boolean = false,
    showStarredEntry: Boolean = false,
    onOpenStarred: () -> Unit = {},
    search: SearchState? = null,
    onSearchQuery: (String) -> Unit = {},
    onSearchKind: (SearchKind) -> Unit = {},
    onSearchSubmit: () -> Unit = {},
    onOpenIssue: (Issue) -> Unit = {},
    onOpenUser: (UserInfo) -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
) {
    val s = search
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onOpenMenu) {
                        SvgIcon(
                            name = if (menuIsBack) "arrow-left" else "three-bars",
                            contentDescription = if (menuIsBack) "返回" else "菜单",
                        )
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
            if (s != null) {
                // ------- V3：首页内嵌搜索框 -------
                OutlinedTextField(
                    value = s.query,
                    onValueChange = onSearchQuery,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    placeholder = { Text("搜索仓库 / 用户 / Issue…") },
                    singleLine = true,
                    leadingIcon = { SvgIcon(name = "search", contentDescription = null, size = 18.dp) },
                    trailingIcon = {
                        if (s.query.isNotBlank()) {
                            IconButton(onClick = { onSearchQuery("") }) {
                                SvgIcon(name = "x", contentDescription = "清空", size = 18.dp)
                            }
                        }
                    },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearchSubmit() }),
                )
            }

            if (s != null && s.query.isNotBlank()) {
                InlineSearchContent(
                    state = s,
                    onSearchKind = onSearchKind,
                    onSearchSubmit = onSearchSubmit,
                    onOpenRepo = onOpenRepo,
                    onOpenIssue = onOpenIssue,
                    onOpenUser = onOpenUser,
                )
            } else {
                RefreshableBox(
                    isRefreshing = isRefreshing,
                    onRefresh = onRefresh,
                ) {
                    when {
                        loading && repos == null -> LoadingView()
                        error != null && repos == null -> ErrorView(error, onRetry = onRefresh)
                        repos.isNullOrEmpty() -> EmptyView(
                            text = "没有仓库",
                            hint = "下拉可刷新；或确认 Token 是否有 repo 权限",
                        )

                        else -> LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (showStarredEntry) {
                                item {
                                    Card(
                                        modifier = Modifier.fillMaxWidth().clickable(onClick = onOpenStarred),
                                        colors = CardDefaults.cardColors(
                                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        ),
                                    ) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            SvgIcon(
                                                name = "star-fill",
                                                contentDescription = null,
                                                size = 20.dp,
                                                tint = MaterialTheme.colorScheme.secondary,
                                            )
                                            Spacer(Modifier.width(10.dp))
                                            Text("我 Star 的仓库", style = MaterialTheme.typography.titleSmall)
                                        }
                                    }
                                }
                            }
                            items(repos, key = { it.id }) { repo ->
                                RepoRow(repo = repo, onClick = { onOpenRepo(repo) })
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 首页内嵌搜索结果：类型切换（仓库 / Issue / 用户）+ 结果列表。 */
@Composable
private fun InlineSearchContent(
    state: SearchState,
    onSearchKind: (SearchKind) -> Unit,
    onSearchSubmit: () -> Unit,
    onOpenRepo: (Repo) -> Unit,
    onOpenIssue: (Issue) -> Unit,
    onOpenUser: (UserInfo) -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchKind.entries.forEach { kind ->
                FilterChip(
                    selected = state.kind == kind,
                    onClick = { onSearchKind(kind) },
                    label = { Text(kind.label) },
                )
            }
        }
        when {
            state.loading -> LoadingView()
            state.error != null -> ErrorView(state.error, onRetry = onSearchSubmit)
            state.kind == SearchKind.REPOS -> if (state.repos.isNullOrEmpty()) {
                EmptyView(text = "没有找到仓库")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.repos, key = { "r${it.id}" }) { repo ->
                        RepoRow(repo = repo, onClick = { onOpenRepo(repo) })
                    }
                }
            }

            state.kind == SearchKind.ISSUES -> if (state.issues.isNullOrEmpty()) {
                EmptyView(text = "没有找到 Issue")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.issues, key = { "i${it.id}" }) { issue ->
                        IssueRow(issue = issue, onClick = { onOpenIssue(issue) })
                    }
                }
            }

            else -> if (state.users.isNullOrEmpty()) {
                EmptyView(text = "没有找到用户")
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(state.users, key = { "u${it.id}" }) { user ->
                        SearchUserRow(user = user, onClick = { onOpenUser(user) })
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchUserRow(user: UserInfo, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(avatarUrl = user.avatarUrl, name = user.login, size = 40.dp)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = user.name?.takeIf { it.isNotBlank() } ?: user.login,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MetaText("@" + user.login + " · ${user.publicRepos} 仓库")
                if (!user.bio.isNullOrBlank()) MetaText(user.bio)
            }
        }
    }
}

@Composable
fun RepoRow(repo: Repo, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (repo.private) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = "私有",
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = repo.fullName.ifBlank { repo.name },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (repo.archived) {
                    Spacer(Modifier.width(6.dp))
                    Text("已归档", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (!repo.description.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = repo.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                repo.language?.let { LanguageDot(it) }
                MetaText("★ ${repo.stargazersCount}")
                MetaText("⑂ ${repo.forksCount}")
                if (repo.openIssuesCount > 0) MetaText("! ${repo.openIssuesCount}")
            }
        }
    }
}
