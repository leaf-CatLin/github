package com.github.catlina.ui.repo

import android.widget.Toast
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.github.catlina.data.model.Repo
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.nav.Routes

/**
 * 仓库设置（V3 仓库操作）：重命名、修改描述、修改可见性（私有/公开）、归档、删除。
 * 仅仓库 owner 可见入口；危险操作（删除）需二次确认。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RepoSettingsScreen(
    repoFullName: String,
    loading: Boolean,
    name: String,
    onNameChange: (String) -> Unit,
    description: String,
    onDescriptionChange: (String) -> Unit,
    private: Boolean,
    onPrivateChange: (Boolean) -> Unit,
    archived: Boolean,
    onArchivedChange: (Boolean) -> Unit,
    saving: Boolean,
    error: String?,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onBack: () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("仓库设置")
                        MetaText(repoFullName)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        SvgIcon(name = "arrow-left", contentDescription = "返回")
                    }
                },
            )
        },
    ) { inner ->
        if (loading) {
            Column(
                modifier = Modifier.fillMaxSize().padding(inner),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                CircularProgressIndicator()
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(inner)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
            ) {
                Text("基础信息", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = name,
                    onValueChange = onNameChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("仓库名称") },
                    singleLine = true,
                    enabled = !saving,
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = description,
                    onValueChange = onDescriptionChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("描述") },
                    minLines = 2,
                    enabled = !saving,
                )
                Spacer(Modifier.height(14.dp))

                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("私有仓库", style = MaterialTheme.typography.bodyMedium)
                                MetaText("开启后仅自己与协作者可见（修改可见度）")
                            }
                            Switch(checked = private, onCheckedChange = onPrivateChange, enabled = !saving)
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("归档仓库", style = MaterialTheme.typography.bodyMedium)
                                MetaText("归档后仓库变为只读")
                            }
                            Switch(checked = archived, onCheckedChange = onArchivedChange, enabled = !saving)
                        }
                    }
                }

                if (error != null) {
                    Spacer(Modifier.height(10.dp))
                    Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }

                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onSave,
                    enabled = !saving && name.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (saving) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(if (saving) "保存中…" else "保存修改")
                }

                Spacer(Modifier.height(24.dp))
                Text(
                    "危险操作",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.error,
                    fontWeight = FontWeight.SemiBold,
                )
                Spacer(Modifier.height(8.dp))
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
                        Text(
                            "删除仓库后所有代码、Issue、PR 与设置将永久丢失，且不可恢复。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = { confirmDelete = true },
                            enabled = !saving,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            SvgIcon(
                                name = "trash",
                                contentDescription = null,
                                size = 18.dp,
                                tint = MaterialTheme.colorScheme.error,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("删除仓库（不可恢复）", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除仓库") },
            text = { Text("确定要永久删除 $repoFullName 吗？此操作不可撤销。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    onDelete()
                }) { Text("确认删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消") }
            },
        )
    }
}

/** 仓库设置路由：加载仓库信息 → 编辑 / 删除。 */
@Composable
fun RepoSettingsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repoName: String,
) {
    val context = LocalContext.current
    var repo by remember { mutableStateOf<Repo?>(null) }
    var loading by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var private by remember { mutableStateOf(false) }
    var archived by remember { mutableStateOf(false) }
    var inited by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(owner, repoName) {
        loading = true
        val r = viewModel.loadRepoDetail(owner, repoName)
        loading = false
        if (r == null) {
            error = "无法加载仓库信息"
        } else {
            repo = r
            if (!inited) {
                name = r.name
                description = r.description.orEmpty()
                private = r.private
                archived = r.archived
                inited = true
            }
        }
    }

    RepoSettingsScreen(
        repoFullName = "$owner/$repoName",
        loading = loading,
        name = name,
        onNameChange = { name = it },
        description = description,
        onDescriptionChange = { description = it },
        private = private,
        onPrivateChange = { private = it },
        archived = archived,
        onArchivedChange = { archived = it },
        saving = saving,
        error = error,
        onSave = {
            val current = repo
            val trimmedName = name.trim()
            if (trimmedName.isBlank()) {
                error = "仓库名称不能为空"
            } else if (!saving) {
                saving = true
                error = null
                viewModel.updateRepo(
                    owner = owner,
                    repo = repoName,
                    name = if (current == null || trimmedName != current.name) trimmedName else null,
                    description = description,
                    private = if (current == null || private != current.private) private else null,
                    archived = if (current == null || archived != current.archived) archived else null,
                ) { updated, err ->
                    saving = false
                    if (updated != null) {
                        Toast.makeText(context, "已保存", Toast.LENGTH_SHORT).show()
                        repo = updated
                        viewModel.loadRepos()
                        if (updated.name != repoName) {
                            // 重命名后旧路径失效：回到仓库列表（并刷新）
                            navController.popBackStack(Routes.REPOS, inclusive = false)
                        } else {
                            // 同步本地开关状态（服务端可能规范化）
                            name = updated.name
                            description = updated.description.orEmpty()
                            private = updated.private
                            archived = updated.archived
                        }
                    } else {
                        error = err ?: "保存失败"
                    }
                }
            }
        },
        onDelete = {
            if (!saving) {
                saving = true
                error = null
                viewModel.deleteRepo(owner, repoName) { err ->
                    saving = false
                    if (err == null) {
                        Toast.makeText(context, "仓库已删除", Toast.LENGTH_SHORT).show()
                        viewModel.loadRepos()
                        navController.popBackStack(Routes.REPOS, inclusive = false)
                    } else {
                        error = err
                    }
                }
            }
        },
        onBack = { navController.popBackStack() },
    )
}
