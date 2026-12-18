package com.github.catlina.ui.pulls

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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.SvgIcon
import com.github.catlina.ui.nav.Routes

/**
 * 提交 Pull Request：指定「目标仓库 + base 分支」与「来源（head）用户 + 分支」。
 *
 * GitHub 语义：同仓库 PR head 直接填分支名；跨仓库 PR 要求来源为用户 fork 的同名仓库，
 * head 写成 `owner:branch`（GitHub 以 fork 网络定位来源仓库）。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CreatePullScreen(
    repoFullName: String,
    targetRepo: String,
    onTargetRepoChange: (String) -> Unit,
    baseBranch: String,
    onBaseBranchChange: (String) -> Unit,
    headOwner: String,
    onHeadOwnerChange: (String) -> Unit,
    headBranch: String,
    onHeadBranchChange: (String) -> Unit,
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
                        Text("提交 Pull Request")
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
            MetaText("目标仓库（owner/repo）")
            OutlinedTextField(
                value = targetRepo,
                onValueChange = onTargetRepoChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !submitting,
            )
            Spacer(Modifier.height(10.dp))
            MetaText("目标分支 base（合入到）")
            OutlinedTextField(
                value = baseBranch,
                onValueChange = onBaseBranchChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("例如 main") },
                enabled = !submitting,
            )
            Spacer(Modifier.height(10.dp))
            MetaText("来源分支所在用户（fork 的 owner；同仓库时与目标仓库 owner 相同）")
            OutlinedTextField(
                value = headOwner,
                onValueChange = onHeadOwnerChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("例如 leaf-CatLin") },
                enabled = !submitting,
            )
            Spacer(Modifier.height(10.dp))
            MetaText("来源分支 head（改动所在分支）")
            OutlinedTextField(
                value = headBranch,
                onValueChange = onHeadBranchChange,
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text("例如 feature/xxx") },
                enabled = !submitting,
            )
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = title,
                onValueChange = onTitleChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("标题") },
                singleLine = true,
                enabled = !submitting,
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = body,
                onValueChange = onBodyChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("说明（支持 Markdown）") },
                minLines = 5,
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
                Text(if (submitting) "提交中…" else "提交 Pull Request")
            }
        }
    }
}

/** 提交 PR 路由：预填当前仓库与默认分支、当前用户；成功后进入新 PR 详情。 */
@Composable
fun CreatePullRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repo: String,
) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    var targetRepo by remember { mutableStateOf("$owner/$repo") }
    var baseBranch by remember { mutableStateOf("") }
    var headOwner by remember { mutableStateOf("") }
    var headBranch by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val repoFullName = "$owner/$repo"

    LaunchedEffect(owner, repo) {
        if (viewModel.profile.value.data == null) viewModel.loadProfile()
        val info = viewModel.loadRepoDetail(owner, repo)
        if (info != null && baseBranch.isBlank()) baseBranch = info.defaultBranch
    }
    LaunchedEffect(profile.data?.login) {
        val login = profile.data?.login
        if (!login.isNullOrBlank() && headOwner.isBlank()) headOwner = login
    }

    CreatePullScreen(
        repoFullName = repoFullName,
        targetRepo = targetRepo,
        onTargetRepoChange = { targetRepo = it },
        baseBranch = baseBranch,
        onBaseBranchChange = { baseBranch = it },
        headOwner = headOwner,
        onHeadOwnerChange = { headOwner = it },
        headBranch = headBranch,
        onHeadBranchChange = { headBranch = it },
        title = title,
        onTitleChange = { title = it },
        body = body,
        onBodyChange = { body = it },
        submitting = submitting,
        error = error,
        onSubmit = {
            val parts = targetRepo.trim().split('/')
            val tOwner = parts.getOrNull(0)?.trim().orEmpty()
            val tRepo = parts.getOrNull(1)?.trim().orEmpty()
            val hOwner = headOwner.trim()
            val hBranch = headBranch.trim()
            val bBase = baseBranch.trim()
            when {
                tOwner.isBlank() || tRepo.isBlank() -> error = "目标仓库格式应为 owner/repo"
                bBase.isBlank() -> error = "请填写目标分支（base）"
                hOwner.isBlank() -> error = "请填写来源分支所在用户"
                hBranch.isBlank() -> error = "请填写来源分支（head）"
                title.isBlank() -> error = "请填写标题"
                submitting -> Unit
                else -> {
                    // 同仓库：head = 分支名；跨仓库：head = owner:branch
                    val head = if (hOwner == tOwner) hBranch else "$hOwner:$hBranch"
                    submitting = true
                    error = null
                    viewModel.createPull(tOwner, tRepo, title.trim(), body, head, bBase) { pr, err ->
                        submitting = false
                        if (pr != null) {
                            if (tOwner == owner && tRepo == repo) {
                                viewModel.loadPulls(owner, repo, repoFullName, "open", silent = true, forceRefresh = true)
                            }
                            if (viewModel.myPulls.value.data != null) viewModel.loadMyPulls()
                            navController.navigate(Routes.prDetail(tOwner, tRepo, pr.number)) {
                                popUpTo(Routes.PR_CREATE) { inclusive = true }
                            }
                        } else {
                            error = err ?: "提交失败"
                        }
                    }
                }
            }
        },
        onBack = { navController.popBackStack() },
    )
}
