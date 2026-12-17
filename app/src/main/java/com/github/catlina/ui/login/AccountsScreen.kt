package com.github.catlina.ui.login

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.github.catlina.data.auth.TokenAccount
import com.github.catlina.data.auth.TokenKind
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.MetaText

/**
 * 多账号管理：切换 / 重命名 / 删除（需求②）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AccountsScreen(
    accounts: List<TokenAccount>,
    activeId: String?,
    onBack: () -> Unit,
    onAdd: () -> Unit,
    onSwitch: (String) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    var renaming by remember { mutableStateOf<TokenAccount?>(null) }
    var deleting by remember { mutableStateOf<TokenAccount?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("账号管理") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Filled.Add, contentDescription = "添加账号")
            }
        },
    ) { inner ->
        if (accounts.isEmpty()) {
            EmptyView(
                text = "还没有保存的账号",
                hint = "点击右下角添加一个 Token",
                modifier = Modifier.padding(inner),
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(inner),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(accounts, key = { it.id }) { account ->
                    AccountRow(
                        account = account,
                        active = account.id == activeId,
                        onSwitch = { onSwitch(account.id) },
                        onRename = { renaming = account },
                        onDelete = { deleting = account },
                    )
                }
            }
        }
    }

    renaming?.let { account ->
        RenameDialog(
            initial = account.label,
            onDismiss = { renaming = null },
            onConfirm = { newLabel ->
                onRename(account.id, newLabel)
                renaming = null
            },
        )
    }

    deleting?.let { account ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("删除账号") },
            text = { Text("确定要删除「${account.label}」吗？该账号的私有缓存也会一并清除。") },
            confirmButton = {
                TextButton(onClick = {
                    onDelete(account.id)
                    deleting = null
                }) { Text("删除") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun AccountRow(
    account: TokenAccount,
    active: Boolean,
    onSwitch: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onSwitch),
        colors = CardDefaults.cardColors(
            containerColor = if (active) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = if (active) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                contentDescription = if (active) "当前账号" else "未激活",
                tint = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(account.label, style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(2.dp))
                MetaText(kindLabel(account.kind) + " · ID " + account.id)
                if (account.scopes.isNotEmpty()) {
                    MetaText("scopes: " + account.scopes.joinToString(", "))
                }
            }
            IconButton(onClick = onRename) {
                Icon(Icons.Filled.Edit, contentDescription = "重命名", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onDelete) {
                Icon(
                    Icons.Filled.Delete,
                    contentDescription = "删除",
                    modifier = Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

fun kindLabel(kind: TokenKind): String = when (kind) {
    TokenKind.CLASSIC -> "经典 PAT"
    TokenKind.FINE_GRAINED -> "细粒度 PAT"
    TokenKind.OAUTH -> "OAuth"
    TokenKind.UNKNOWN -> "未知类型"
}

@Composable
private fun RenameDialog(initial: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var text by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("重命名账号") },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                label = { Text("备注名") },
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(text.ifBlank { initial }) }, enabled = text.isNotBlank()) {
                Text("保存")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 账号卡片里显示的 Token 指纹占位（此处保留给未来展示脱敏 token）。 */
@Composable
fun MaskedTokenHint(modifier: Modifier = Modifier) {
    Text(
        text = "••••••••",
        modifier = modifier,
        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
    )
}
