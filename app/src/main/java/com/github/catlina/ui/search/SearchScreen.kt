package com.github.catlina.ui.search

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Search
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.Repo
import com.github.catlina.data.model.UserInfo
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.issues.IssueRow
import com.github.catlina.ui.repos.RepoRow

/** 搜索类型。 */
enum class SearchKind(val label: String, val query: String) {
    REPOS("仓库", "repositories"),
    ISSUES("Issue", "issues"),
    USERS("用户", "users"),
}

/** 搜索页（用户明确要求「还有 search」）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(
    query: String,
    kind: SearchKind,
    repos: List<Repo>?,
    issues: List<Issue>?,
    users: List<UserInfo>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onQueryChange: (String) -> Unit,
    onKindChange: (SearchKind) -> Unit,
    onSearch: () -> Unit,
    onRefresh: () -> Unit,
    onOpenRepo: (Repo) -> Unit,
    onOpenIssue: (Issue) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("搜索") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                placeholder = { Text("搜索仓库、Issue、用户…") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                trailingIcon = {
                    IconButton(onClick = onSearch) {
                        Icon(Icons.Filled.Search, contentDescription = "搜索")
                    }
                },
            )

            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SearchKind.entries.forEach { k ->
                    FilterChip(
                        selected = kind == k,
                        onClick = { onKindChange(k) },
                        label = { Text(k.label) },
                    )
                }
            }

            RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh) {
                when {
                    loading -> LoadingView()
                    error != null -> ErrorView(error, onRetry = onSearch)
                    query.isBlank() -> EmptyView(text = "输入关键词开始搜索")
                    else -> when (kind) {
                        SearchKind.REPOS -> if (repos.isNullOrEmpty()) {
                            EmptyView(text = "没有找到仓库")
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(repos, key = { "r${it.id}" }) { repo ->
                                    RepoRow(repo = repo, onClick = { onOpenRepo(repo) })
                                }
                            }
                        }

                        SearchKind.ISSUES -> if (issues.isNullOrEmpty()) {
                            EmptyView(text = "没有找到 Issue")
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(issues, key = { "i${it.id}" }) { issue ->
                                    IssueRow(issue = issue, onClick = { onOpenIssue(issue) })
                                }
                            }
                        }

                        SearchKind.USERS -> if (users.isNullOrEmpty()) {
                            EmptyView(text = "没有找到用户")
                        } else {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                items(users, key = { "u${it.id}" }) { user ->
                                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                                        Text(
                                            text = user.name?.takeIf { it.isNotBlank() } ?: user.login,
                                            style = MaterialTheme.typography.titleSmall,
                                        )
                                        MetaText("@" + user.login + "  ·  ${user.publicRepos} 仓库")
                                        if (!user.bio.isNullOrBlank()) MetaText(user.bio)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
