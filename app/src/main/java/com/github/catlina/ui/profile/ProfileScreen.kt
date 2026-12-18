package com.github.catlina.ui.profile

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.github.catlina.data.auth.Permission
import com.github.catlina.data.auth.PermissionSet
import com.github.catlina.data.auth.TokenKind
import com.github.catlina.data.model.UserInfo
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatRow
import com.github.catlina.ui.common.StatusBadge
import com.github.catlina.ui.common.UserAvatar
import com.github.catlina.ui.login.kindLabel

/**
 * 用户信息页（对应 tmp/user/{Token_ID}/INFO.json）。
 * 同时展示「自动探测到的权限清单」——需求①的可视化。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ProfileScreen(
    user: UserInfo?,
    permissions: PermissionSet,
    tokenId: String?,
    tokenKind: TokenKind,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onManageAccounts: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNotifications: (() -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("我的") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    androidx.compose.material3.TextButton(onClick = onManageAccounts) { Text("账号") }
                    androidx.compose.material3.TextButton(onClick = onOpenSettings) { Text("设置") }
                },
            )
        },
    ) { inner ->
        RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.padding(inner)) {
            when {
                loading && user == null -> LoadingView()
                error != null && user == null -> ErrorView(error, onRetry = onRefresh)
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
                                UserAvatar(
                                    avatarUrl = user?.avatarUrl,
                                    name = user?.login ?: "-",
                                    size = 64.dp,
                                )
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = user?.name?.takeIf { it.isNotBlank() } ?: user?.login ?: "-",
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    MetaText("@" + (user?.login ?: "-"))
                                }
                            }
                            if (!user?.bio.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                Text(user!!.bio!!, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (!user?.company.isNullOrBlank()) {
                                Spacer(Modifier.height(6.dp))
                                MetaText(user.company!!)
                            }
                            if (!user?.location.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                MetaText(user.location!!)
                            }
                            if (!user?.blog.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                MetaText(user.blog!!)
                            }
                            Spacer(Modifier.height(14.dp))
                            StatRow(
                                "仓库" to (user?.publicRepos?.toString() ?: "-"),
                                "粉丝" to (user?.followers?.toString() ?: "-"),
                                "关注" to (user?.following?.toString() ?: "-"),
                                "Gist" to (user?.publicGists?.toString() ?: "-"),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("当前登录", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(8.dp))
                            LabeledRow("Token 类型", kindLabel(tokenKind))
                            LabeledRow("Token ID", tokenId ?: "-")
                            LabeledRow("探测状态", if (permissions.resolved) "已完成" else "未完成")
                            if (permissions.scopes.isNotEmpty()) {
                                LabeledRow("OAuth Scopes", permissions.scopes.joinToString(", "))
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    // 通知入口：无 NOTIFICATION_READ 权限时隐藏（需求①）
                    if (onOpenNotifications != null && !permissions.isDenied(Permission.NOTIFICATION_READ)) {
                        OutlinedButton(
                            onClick = onOpenNotifications,
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("通知") }
                        Spacer(Modifier.height(12.dp))
                    }

                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Text("自动探测的权限", style = MaterialTheme.typography.titleSmall)
                            Spacer(Modifier.height(4.dp))
                            MetaText("无权限的功能会被隐藏；若被触达则提示「无权限」")
                            Spacer(Modifier.height(10.dp))
                            Permission.entries.forEach { permission ->
                                val granted = permission in permissions
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(permission.label, style = MaterialTheme.typography.bodyMedium)
                                    StatusBadge(
                                        text = if (granted) "有权限" else "无权限",
                                        color = if (granted) {
                                            MaterialTheme.colorScheme.secondary
                                        } else {
                                            MaterialTheme.colorScheme.error
                                        },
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

@Composable
private fun LabeledRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, style = MaterialTheme.typography.bodySmall)
    }
}
