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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Repo
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.LanguageDot
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox

/** 仓库列表（Code 功能入口）。 */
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
    onOpenSearch: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenMenu: () -> Unit,
    showStarredEntry: Boolean = true,
    onOpenStarred: () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = { TextButton(onClick = onOpenMenu) { Text("菜单") } },
                actions = {
                    TextButton(onClick = onOpenSearch) { Text("搜索") }
                    TextButton(onClick = onOpenProfile) { Text("我的") }
                },
            )
        },
    ) { inner ->
        RefreshableBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.padding(inner),
        ) {
            when {
                loading && repos == null -> LoadingView()
                error != null && repos == null -> com.github.catlina.ui.common.ErrorView(error, onRetry = onRefresh)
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
                                    Icon(Icons.Filled.Star, contentDescription = null, tint = MaterialTheme.colorScheme.secondary)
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
