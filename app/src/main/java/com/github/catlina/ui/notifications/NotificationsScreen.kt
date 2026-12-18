package com.github.catlina.ui.notifications

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.unit.dp
import com.github.catlina.data.model.Notification
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.ListBottomPadding
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.common.VSpace

/** 通知（收件箱）列表页。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NotificationsScreen(
    notifications: List<Notification>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    noPermission: Boolean,
    onOpenMenu: () -> Unit,
    onRefresh: () -> Unit,
    bottomBar: @Composable () -> Unit = {},
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("收件箱") },
                navigationIcon = {
                    IconButton(onClick = onOpenMenu) {
                        SvgIcon(name = "three-bars", contentDescription = "菜单")
                    }
                },
            )
        },
        bottomBar = bottomBar,
    ) { inner ->
        RefreshableBox(
            isRefreshing = isRefreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize().padding(inner),
        ) {
            when {
                loading && notifications == null -> LoadingView()
                noPermission -> ErrorView("无权限", onRetry = onRefresh)
                error != null && notifications == null -> ErrorView(error, onRetry = onRefresh)
                notifications.isNullOrEmpty() -> EmptyView("没有通知", hint = "有新动态时会显示在这里")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(0.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        top = 8.dp,
                        bottom = ListBottomPadding,
                    ),
                ) {
                    items(notifications, key = { it.id.ifEmpty { it.hashCode().toString() } }) { item ->
                        NotificationRow(item)
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationRow(item: Notification) {
    val unread = item.unread
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (unread) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
            } else {
                MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.padding(end = 8.dp)) {
                    Icon(
                        Icons.Filled.Notifications,
                        contentDescription = null,
                        tint = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = item.subject?.title?.ifBlank { "（无标题）" } ?: "（无标题）",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (unread) FontWeight.SemiBold else FontWeight.Normal,
                    maxLines = 2,
                )
            }
            VSpace(6)
            Row(verticalAlignment = Alignment.CenterVertically) {
                item.repository?.fullName?.takeIf { it.isNotBlank() }?.let {
                    MetaText(it)
                }
                item.subject?.type?.takeIf { it.isNotBlank() }?.let {
                    Box(modifier = Modifier.padding(start = 8.dp)) {
                        StatusBadge(it, MaterialTheme.colorScheme.tertiary)
                    }
                }
                item.reason?.takeIf { it.isNotBlank() }?.let {
                    Box(modifier = Modifier.padding(start = 8.dp)) {
                        MetaText(it)
                    }
                }
            }
        }
    }
}
