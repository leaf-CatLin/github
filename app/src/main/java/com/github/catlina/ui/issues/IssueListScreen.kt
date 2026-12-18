package com.github.catlina.ui.issues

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Issue
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LabelChip
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.common.parseHexColor

/** Issue 列表。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IssueListScreen(
    repoFullName: String,
    state: String,
    issues: List<Issue>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onStateChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (Issue) -> Unit,
    onCreate: (() -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Issue")
                        MetaText(repoFullName)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (onCreate != null) {
                        IconButton(onClick = onCreate) {
                            SvgIcon(name = "plus", contentDescription = "提交 Issue")
                        }
                    }
                },
            )
        },
    ) { inner ->
        Column(modifier = Modifier.fillMaxSize().padding(inner)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state == "open",
                    onClick = { onStateChange("open") },
                    label = { Text("Open") },
                )
                FilterChip(
                    selected = state == "closed",
                    onClick = { onStateChange("closed") },
                    label = { Text("Closed") },
                )
                FilterChip(
                    selected = state == "all",
                    onClick = { onStateChange("all") },
                    label = { Text("All") },
                )
            }

            RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh) {
                when {
                    loading && issues == null -> LoadingView()
                    error != null && issues == null -> ErrorView(error, onRetry = onRefresh)
                    issues.isNullOrEmpty() -> EmptyView(text = "没有 Issue")
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(issues, key = { it.id }) { issue ->
                            IssueRow(issue = issue, onClick = { onOpen(issue) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun IssueRow(issue: Issue, onClick: () -> Unit) {
    val stateColor = when (issue.state) {
        "open" -> MaterialTheme.colorScheme.secondary
        "closed" -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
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
                    text = "#${issue.number}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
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
            if (issue.labels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    issue.labels.take(3).forEach { label ->
                        LabelChip(label.name, label.color)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            MetaText("${issue.user?.login ?: "-"} · 评论 ${issue.comments}")
        }
    }
}
