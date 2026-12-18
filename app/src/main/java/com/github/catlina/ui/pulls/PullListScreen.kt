package com.github.catlina.ui.pulls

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
import com.github.catlina.data.model.PullRequest
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LabelChip
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.SvgIcon

/** Pull Request 列表。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PullListScreen(
    repoFullName: String,
    state: String,
    pulls: List<PullRequest>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onStateChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onOpen: (PullRequest) -> Unit,
    onCreate: (() -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Pull Request")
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
                            SvgIcon(name = "plus", contentDescription = "提交 Pull Request")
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
                FilterChip(selected = state == "open", onClick = { onStateChange("open") }, label = { Text("Open") })
                FilterChip(selected = state == "closed", onClick = { onStateChange("closed") }, label = { Text("Closed") })
                FilterChip(selected = state == "all", onClick = { onStateChange("all") }, label = { Text("All") })
            }

            RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh) {
                when {
                    loading && pulls == null -> LoadingView()
                    error != null && pulls == null -> ErrorView(error, onRetry = onRefresh)
                    pulls.isNullOrEmpty() -> EmptyView(text = "没有 Pull Request")
                    else -> LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(pulls, key = { it.id }) { pr ->
                            PullRow(pr = pr, onClick = { onOpen(pr) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PullRow(pr: PullRequest, onClick: () -> Unit) {
    val badge: Pair<String, androidx.compose.ui.graphics.Color> = when {
        pr.merged -> "Merged" to androidx.compose.ui.graphics.Color(0xFF8250DF)
        pr.state == "open" -> "Open" to MaterialTheme.colorScheme.secondary
        else -> "Closed" to MaterialTheme.colorScheme.error
    }
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusBadge(badge.first, badge.second)
                Spacer(Modifier.padding(horizontal = 4.dp))
                Text("#${pr.number}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (pr.draft) {
                    Spacer(Modifier.padding(horizontal = 4.dp))
                    Text("草稿", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = pr.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (pr.labels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    pr.labels.take(3).forEach { LabelChip(it.name, it.color) }
                }
            }
            Spacer(Modifier.height(6.dp))
            MetaText(
                buildString {
                    append(pr.user?.login ?: "-")
                    if (pr.head?.ref != null && pr.base?.ref != null) {
                        append("  ${pr.head.ref} ← ${pr.base.ref}")
                    }
                    append("  +${pr.additions} -${pr.deletions}")
                },
            )
        }
    }
}
