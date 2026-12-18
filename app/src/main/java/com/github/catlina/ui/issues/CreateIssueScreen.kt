package com.github.catlina.ui.issues

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.nav.Routes

/** 提交 Issue（标题 + Markdown 描述）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreateIssueScreen(
    repoFullName: String,
    title: String,
    onTitleChange: (String) -> Unit,
    body: String,
    onBodyChange: (String) -> Unit,
    submitting: Boolean,
    error: String?,
    onSubmit: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("提交 Issue")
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
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(inner)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("标题") },
                placeholder = { Text("一句话说明问题 / 需求") },
                singleLine = true,
                enabled = !submitting,
            )
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = body,
                onValueChange = onBodyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("描述（支持 Markdown）") },
                placeholder = { Text("复现步骤、期望行为、截图等…") },
                minLines = 8,
                enabled = !submitting,
            )
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = onSubmit,
                enabled = title.isNotBlank() && !submitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (submitting) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                }
                Text(if (submitting) "提交中…" else "提交 Issue")
            }
        }
    }
}

/** 提交 Issue 路由：成功后进入新 Issue 详情并刷新列表。 */
@Composable
fun CreateIssueRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
) {
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val repoFullName = "$owner/$repo"

    LaunchedEffect(owner, repo) { error = null }

    CreateIssueScreen(
        repoFullName = repoFullName,
        title = title,
        onTitleChange = { title = it },
        body = body,
        onBodyChange = { body = it },
        submitting = submitting,
        error = error,
        onSubmit = {
            if (!submitting && title.isNotBlank()) {
                submitting = true
                error = null
                viewModel.createIssue(owner, repo, title.trim(), body) { issue, err ->
                    submitting = false
                    if (issue != null) {
                        // 列表页数据刷新（open tab），再跳到新 Issue 详情
                        viewModel.loadIssues(owner, repo, repoFullName, "open", silent = true, forceRefresh = true)
                        navController.navigate(Routes.issueDetail(owner, repo, issue.number)) {
                            popUpTo(Routes.ISSUE_CREATE) { inclusive = true }
                        }
                    } else {
                        error = err ?: "提交失败"
                    }
                }
            }
        },
        onBack = { navController.popBackStack() },
    )
}
