package com.github.catlina.ui.contributors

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.model.Contributor
import com.github.catlina.data.model.UserInfo
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.EmptyView
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.UserAvatar
import com.github.catlina.ui.nav.Routes

/**
 * 贡献者详情：每个贡献者一行（头像 + 昵称 + 简介），点击进入用户主页。
 *
 * 简介不在 `/contributors` 响应里，通过 `GET /users/{login}` 按行按需加载（仅可见行触发请求），
 * 成功结果缓存在 ViewModel 的 [AppViewModel.userInfos] 中，重复进入不重复请求。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContributorsScreen(
    repoFullName: String,
    contributors: List<Contributor>?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    userInfos: Map<String, UserInfo>,
    onLoadUserInfo: (String) -> Unit,
    onOpenUser: (String) -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("贡献者", maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        val list = contributors
        RefreshableBox(isRefreshing = isRefreshing, onRefresh = onRefresh, modifier = Modifier.padding(inner)) {
            when {
                loading && list == null -> LoadingView()
                error != null && list == null -> ErrorView(error, onRetry = onRefresh)
                list.isNullOrEmpty() -> EmptyView(text = "暂无贡献者")
                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item(key = "__count__") {
                        Text(
                            text = "共 ${list.size} 位贡献者",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(bottom = 4.dp),
                        )
                    }
                    items(list, key = { it.login.ifEmpty { it.id.toString() } }) { contributor ->
                        // 行进入组合时按需拉取该用户的公开信息（简介/昵称）
                        LaunchedEffect(contributor.login) { onLoadUserInfo(contributor.login) }
                        ContributorRow(
                            contributor = contributor,
                            info = userInfos[contributor.login],
                            onClick = { onOpenUser(contributor.login) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ContributorRow(contributor: Contributor, info: UserInfo?, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(
                avatarUrl = contributor.avatarUrl,
                name = contributor.login,
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = info?.name?.takeIf { it.isNotBlank() } ?: contributor.login,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    MetaText("@${contributor.login} · ${contributor.contributions} 次贡献")
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = when {
                        info == null -> "简介加载中…"
                        info.bio.isNullOrBlank() -> "暂无简介"
                        else -> info.bio
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = "进入用户主页",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 贡献者详情路由：复用仓库主页已加载的贡献者列表；进入时刷新一次。 */
@Composable
fun ContributorsRoute(
    viewModel: AppViewModel,
    navController: NavHostController,
    owner: String,
    repoName: String,
) {
    val contributors by viewModel.contributors.collectAsStateWithLifecycle()
    val userInfos by viewModel.userInfos.collectAsStateWithLifecycle()

    LaunchedEffect(owner, repoName) {
        viewModel.loadContributors(owner, repoName)
    }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadContributors(owner, repoName, force = true) }

    ContributorsScreen(
        repoFullName = "$owner/$repoName",
        contributors = contributors.data,
        loading = contributors.loading,
        isRefreshing = contributors.isRefreshing,
        error = contributors.error,
        userInfos = userInfos,
        onLoadUserInfo = { login -> viewModel.loadUserInfo(login) },
        onOpenUser = { login -> navController.navigate(Routes.user(login)) },
        onRefresh = { viewModel.loadContributors(owner, repoName, force = true) },
        onBack = { navController.popBackStack() },
    )
}
