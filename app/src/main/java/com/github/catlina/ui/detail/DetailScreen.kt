package com.github.catlina.ui.detail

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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CallMerge
import androidx.compose.material.icons.filled.ChatBubbleOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Comment
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.Label
import com.github.catlina.data.model.PullRequest
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LabelChip
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.VSpace
import com.github.catlina.ui.markdown.MarkdownText
import com.github.catlina.ui.markdown.repoImageResolver

/** Issue / PR 详情页（两者共用布局，差异在头部信息区）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    isPull: Boolean,
    repoFullName: String,
    issue: Issue?,
    pull: PullRequest?,
    comments: List<Comment>,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val number = issue?.number ?: pull?.number ?: 0
    val title = issue?.title ?: pull?.title ?: "详情"
    // 正文 / 评论里的相对图片地址按默认分支（raw.githubusercontent 支持 HEAD）解析
    val owner = repoFullName.substringBefore('/', "")
    val repoName = repoFullName.substringAfter('/', "")
    val markdownImageResolver = remember(repoFullName) { repoImageResolver(owner, repoName, "HEAD", "") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            (if (isPull) "PR #" else "Issue #") + number,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        MetaText(repoFullName)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.padding(inner)) {
            when {
                loading && issue == null && pull == null -> LoadingView()
                error != null && issue == null && pull == null -> ErrorView(error, onRetry = onRefresh)
                issue == null && pull == null -> ErrorView("内容不存在")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                        ) {
                            Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        if (isPull) Icons.Filled.CallMerge else Icons.Filled.ErrorOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        title,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                VSpace(8)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val stateText = when {
                                        pull?.merged == true -> "已合并"
                                        pull != null -> pull.state
                                        issue != null -> issue.state
                                        else -> ""
                                    }
                                    val stateColor = when {
                                        pull?.merged == true || stateText == "open" -> androidx.compose.ui.graphics.Color(0xFF2DA44E)
                                        stateText == "closed" -> androidx.compose.ui.graphics.Color(0xFFCF222E)
                                        else -> MaterialTheme.colorScheme.outline
                                    }
                                    StatusBadge(stateText, stateColor)
                                    if (pull?.draft == true) {
                                        StatusBadge("草稿", MaterialTheme.colorScheme.outline)
                                    }
                                }
                                VSpace(8)
                                MetaText(
                                    "由 " + (issue?.user?.login ?: pull?.user?.login ?: "unknown") +
                                        " 创建 · " + (issue?.createdAt ?: pull?.createdAt ?: ""),
                                )
                                if (!issue?.body.isNullOrBlank() || !pull?.body.isNullOrBlank()) {
                                    VSpace(10)
                                    // Issue / PR 正文按 GitHub Markdown 渲染（标题、列表、代码块、链接、图片、HTML 等）
                                    MarkdownText(
                                        markdown = issue?.body ?: pull?.body ?: "",
                                        modifier = Modifier.fillMaxWidth(),
                                        scrollable = false,
                                        imageResolver = markdownImageResolver,
                                        contentPadding = PaddingValues(0.dp),
                                    )
                                }
                                val labels: List<Label> = issue?.labels ?: pull?.labels ?: emptyList()
                                if (labels.isNotEmpty()) {
                                    VSpace(10)
                                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        labels.take(6).forEach { LabelChip(it.name, it.color) }
                                    }
                                }
                                // PR 专有：分支流向与变更统计
                                if (pull != null) {
                                    VSpace(10)
                                    MetaText(
                                        "分支：" + (pull.head?.ref ?: "?") + " → " + (pull.base?.ref ?: "?") +
                                            " · +" + pull.additions + " / -" + pull.deletions +
                                            " · " + pull.changedFiles + " 个文件",
                                    )
                                }
                                if (issue != null) {
                                    VSpace(8)
                                    MetaText("评论 " + issue.comments + " 条 · 创建于 " + issue.createdAt)
                                }
                            }
                        }
                    }

                    item {
                        Text("评论（${comments.size}）", style = MaterialTheme.typography.titleSmall)
                    }

                    if (comments.isEmpty()) {
                        item {
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        Icons.Filled.ChatBubbleOutline,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    MetaText("暂无评论")
                                }
                            }
                        }
                    } else {
                        items(comments) { comment ->
                            Card(modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(
                                            comment.user?.login ?: "ghost",
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        MetaText(comment.createdAt ?: "")
                                    }
                                    VSpace(6)
                                    // 评论正文同样按 Markdown 渲染
                                    MarkdownText(
                                        markdown = comment.body ?: "",
                                        modifier = Modifier.fillMaxWidth(),
                                        scrollable = false,
                                        imageResolver = markdownImageResolver,
                                        contentPadding = PaddingValues(0.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

