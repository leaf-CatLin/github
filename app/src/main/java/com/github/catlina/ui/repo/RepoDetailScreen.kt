package com.github.catlina.ui.repo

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountTree
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.auth.PermissionSet
import com.github.catlina.data.model.Contributor
import com.github.catlina.data.model.Repo
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LanguageDot
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatRow
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.common.UserAvatar
import com.github.catlina.ui.markdown.MarkdownText
import com.github.catlina.ui.markdown.repoImageResolver

/**
 * 仓库详情 = 功能入口页。
 *
 * 需求①：**无权限的入口直接隐藏**（不渲染），而不是灰掉。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoDetailScreen(
    repo: Repo?,
    permissions: PermissionSet,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    readmeContent: String?,
    readmeLoading: Boolean,
    readmeError: String?,
    contributors: List<Contributor>?,
    contributorsLoading: Boolean,
    /** 当前用户是否已 Star / Watch（null = 未知）。 */
    starred: Boolean?,
    watching: Boolean?,
    onToggleStar: () -> Unit,
    onToggleWatch: () -> Unit,
    onFork: () -> Unit,
    /** 仓库设置入口（仅 owner 可见；null 时不显示）。 */
    onOpenRepoSettings: (() -> Unit)?,
    onOpenUser: (String) -> Unit,
    onOpenContributors: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onOpenCode: () -> Unit,
    onOpenBranches: () -> Unit,
    onOpenIssues: () -> Unit,
    onOpenPulls: () -> Unit,
    onOpenRepo: (owner: String, repo: String) -> Unit,
    onDenied: (Permission) -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        repo?.fullName ?: "仓库",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (onOpenRepoSettings != null) {
                        IconButton(onClick = onOpenRepoSettings) {
                            SvgIcon(name = "gear", contentDescription = "仓库设置")
                        }
                    }
                },
            )
        },
    ) { inner ->
        RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.padding(inner)) {
            when {
                loading && repo == null -> LoadingView()
                error != null && repo == null -> ErrorView(error, onRetry = onRefresh)
                repo == null -> ErrorView("仓库不存在")
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (repo.private) {
                                    Icon(
                                        Icons.Filled.Lock,
                                        contentDescription = "私有",
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(6.dp))
                                }
                                Text(
                                    repo.fullName,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            // ------- 作者主页入口：头像 + 名称，点击进入作者主页 -------
                            Spacer(Modifier.height(10.dp))
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { onOpenUser(repo.ownerLogin) }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                UserAvatar(
                                    avatarUrl = repo.owner?.avatarUrl,
                                    name = repo.ownerLogin,
                                    size = 32.dp,
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(repo.ownerLogin, style = MaterialTheme.typography.titleSmall)
                                    MetaText("查看作者主页")
                                }
                                Icon(
                                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                    contentDescription = "进入作者主页",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp),
                                )
                            }
                            if (!repo.description.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text(repo.description, style = MaterialTheme.typography.bodyMedium)
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                repo.language?.let { LanguageDot(it) }
                                MetaText("默认分支 " + repo.defaultBranch)
                            }
                            Spacer(Modifier.height(14.dp))
                            StatRow(
                                "Star" to repo.stargazersCount.toString(),
                                "Fork" to repo.forksCount.toString(),
                                "Issue" to repo.openIssuesCount.toString(),
                                "大小" to (repo.sizeKb.toString() + " KB"),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // ------- V3：仓库操作按钮（Star / Watch / Fork） -------
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (!permissions.isDenied(Permission.STAR_READ)) {
                            RepoActionButton(
                                icon = if (starred == true) "star-fill" else "star",
                                label = if (starred == true) "已 Star" else "Star",
                                active = starred == true,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleStar,
                            )
                        }
                        if (!permissions.isDenied(Permission.REPO_READ)) {
                            RepoActionButton(
                                icon = if (watching == true) "eye" else "eye-closed",
                                label = if (watching == true) "已 Watch" else "Watch",
                                active = watching == true,
                                modifier = Modifier.weight(1f),
                                onClick = onToggleWatch,
                            )
                            RepoActionButton(
                                icon = "repo-forked",
                                label = "Fork",
                                active = false,
                                modifier = Modifier.weight(1f),
                                onClick = onFork,
                            )
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // ------- 需求④：Fork 仓库展示源仓库 -------
                    val parent = repo.parent
                    if (repo.fork && parent != null) {
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenRepo(parent.ownerLogin, parent.repoName) },
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.CallMerge,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Fork 自 ${parent.fullName}",
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    MetaText("点击查看源仓库")
                                }
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    // ------- 贡献者：最多展示前 7 位，标题带总共人数；点击卡片进入详情 -------
                    val contributorList = contributors
                    if (contributorsLoading && contributorList == null) {
                        MetaText("贡献者加载中…")
                        Spacer(Modifier.height(16.dp))
                    } else if (!contributorList.isNullOrEmpty()) {
                        Text("贡献者（${contributorList.size} 人）", style = MaterialTheme.typography.titleSmall)
                        Spacer(Modifier.height(8.dp))
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(onClick = onOpenContributors),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    contributorList.take(7).forEach { contributor ->
                                        // 点击头像直接进入该用户主页（子点击优先于卡片点击）
                                        UserAvatar(
                                            avatarUrl = contributor.avatarUrl,
                                            name = contributor.login,
                                            size = 36.dp,
                                            modifier = Modifier.clickable { onOpenUser(contributor.login) },
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                MetaText("点击卡片查看全部贡献者，点击头像进入主页 ›")
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    }

                    // ------- 功能入口（README 上方） -------
                    Text("功能", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))

                    // ------- 需求① 核心：无权限入口隐藏 -------
                    if (!permissions.isDenied(Permission.REPO_READ)) {
                        EntryCard(
                            icon = Icons.Filled.Code,
                            title = "代码",
                            subtitle = "浏览 ${repo.defaultBranch} 分支的文件与内容",
                            onClick = onOpenCode,
                        )
                    }
                    if (!permissions.isDenied(Permission.REPO_READ)) {
                        EntryCard(
                            icon = Icons.Filled.AccountTree,
                            title = "分支",
                            subtitle = "切换分支查看",
                            onClick = onOpenBranches,
                        )
                    }
                    if (!permissions.isDenied(Permission.ISSUE_READ)) {
                        EntryCard(
                            icon = Icons.Filled.ErrorOutline,
                            title = "Issue",
                            subtitle = "查看 Issue 列表与详情",
                            onClick = onOpenIssues,
                        )
                    }
                    if (!permissions.isDenied(Permission.PR_READ)) {
                        EntryCard(
                            icon = Icons.Filled.CallMerge,
                            title = "Pull Request",
                            subtitle = "查看 PR 列表与详情",
                            onClick = onOpenPulls,
                        )
                    }

                    val nothing = Permission.entries
                        .filter { it == Permission.REPO_READ || it == Permission.ISSUE_READ || it == Permission.PR_READ }
                        .all { permissions.isDenied(it) }
                    if (nothing) {
                        Spacer(Modifier.height(8.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                Text("无权限", style = MaterialTheme.typography.titleSmall)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "当前 Token 无法访问该仓库的任何功能。请换用有 repo 权限的 Token。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(16.dp))

                    // ------- 需求②：README 展示到仓库主页 -------
                    Text("README", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        when {
                            readmeLoading && readmeContent == null -> LoadingView(Modifier.padding(18.dp))
                            readmeError != null -> Text(
                                "README 加载失败",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            readmeContent.isNullOrBlank() -> Text(
                                "该仓库未提供 README",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(16.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            else -> MarkdownText(
                                markdown = readmeContent,
                                modifier = Modifier.fillMaxWidth(),
                                scrollable = false,
                                imageResolver = remember(repo.ownerLogin, repo.repoName, repo.defaultBranch) {
                                    repoImageResolver(repo.ownerLogin, repo.repoName, repo.defaultBranch, "README.md")
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EntryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                MetaText(subtitle)
            }
        }
    }
}

/** 仓库操作按钮（Star / Watch / Fork）：SVG 图标 + 文本；激活状态用实心按钮。 */
@Composable
private fun RepoActionButton(
    icon: String,
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val padding = PaddingValues(horizontal = 6.dp, vertical = 8.dp)
    if (active) {
        Button(onClick = onClick, modifier = modifier, contentPadding = padding) {
            SvgIcon(name = icon, contentDescription = null, size = 16.dp)
            Spacer(Modifier.width(4.dp))
            Text(label, maxLines = 1)
        }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier, contentPadding = padding) {
            SvgIcon(name = icon, contentDescription = null, size = 16.dp)
            Spacer(Modifier.width(4.dp))
            Text(label, maxLines = 1)
        }
    }
}
