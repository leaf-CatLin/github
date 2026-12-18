package com.github.catlina.ui.user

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import com.github.catlina.data.model.Repo
import com.github.catlina.data.model.UserInfo
import com.github.catlina.ui.AppViewModel
import com.github.catlina.ui.common.ErrorView
import com.github.catlina.ui.common.LanguageDot
import com.github.catlina.ui.common.LoadingView
import com.github.catlina.ui.common.MetaText
import com.github.catlina.ui.common.PollRefresh
import com.github.catlina.ui.common.RefreshableBox
import com.github.catlina.ui.common.StatRow
import com.github.catlina.ui.common.UserAvatar
import com.github.catlina.ui.nav.Routes

/**
 * 任意 GitHub 用户的主页：头像 + 昵称 + 简介 + 统计 + 公开仓库。
 *
 * 入口：仓库主页的作者入口、贡献者头像、贡献者详情行。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UserProfileScreen(
    login: String,
    user: UserInfo?,
    repos: List<Repo>?,
    reposLoading: Boolean,
    reposError: String?,
    loading: Boolean,
    isRefreshing: Boolean,
    error: String?,
    onRefresh: () -> Unit,
    onOpenRepo: (owner: String, repo: String) -> Unit,
    onBack: () -> Unit,
) {
    val uriHandler = LocalUriHandler.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = user?.name?.takeIf { it.isNotBlank() } ?: login,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        MetaText("@$login")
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
                loading && user == null -> LoadingView()
                error != null && user == null -> ErrorView(error, onRetry = onRefresh)
                user == null -> ErrorView("用户不存在", onRetry = onRefresh)
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                ) {
                    // 用户资料卡
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
                    ) {
                        Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                UserAvatar(avatarUrl = user.avatarUrl, name = user.login, size = 72.dp)
                                Spacer(Modifier.width(14.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = user.name?.takeIf { it.isNotBlank() } ?: user.login,
                                        style = MaterialTheme.typography.headlineSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    MetaText("@" + user.login)
                                }
                            }
                            if (!user.bio.isNullOrBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text(user.bio, style = MaterialTheme.typography.bodyMedium)
                            }
                            if (!user.company.isNullOrBlank()) {
                                Spacer(Modifier.height(8.dp))
                                MetaText("公司：" + user.company)
                            }
                            if (!user.location.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                MetaText("所在地：" + user.location)
                            }
                            if (!user.blog.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                MetaText("博客：" + user.blog)
                            }
                            if (!user.email.isNullOrBlank()) {
                                Spacer(Modifier.height(2.dp))
                                MetaText("邮箱：" + user.email)
                            }
                            user.createdAt?.let { created ->
                                Spacer(Modifier.height(2.dp))
                                MetaText("注册于 " + created.take(10))
                            }
                            Spacer(Modifier.height(14.dp))
                            StatRow(
                                "仓库" to user.publicRepos.toString(),
                                "粉丝" to user.followers.toString(),
                                "关注" to user.following.toString(),
                                "Gist" to user.publicGists.toString(),
                            )
                        }
                    }

                    Spacer(Modifier.height(12.dp))

                    if (!user.htmlUrl.isNullOrBlank()) {
                        OutlinedButton(
                            onClick = { uriHandler.openUri(user.htmlUrl) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("在浏览器中打开 GitHub 主页") }
                        Spacer(Modifier.height(12.dp))
                    }

                    // 公开仓库
                    Text("公开仓库", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(8.dp))
                    val repoList = repos
                    when {
                        reposLoading && repoList == null -> LoadingView(Modifier.padding(18.dp))
                        reposError != null && repoList == null -> MetaText("仓库加载失败：$reposError")
                        repoList.isNullOrEmpty() -> MetaText("暂无公开仓库")
                        else -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            repoList.forEach { repo ->
                                UserRepoRow(repo = repo, onClick = { onOpenRepo(repo.ownerLogin, repo.repoName) })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun UserRepoRow(repo: Repo, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (repo.private) {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = "私有",
                        modifier = Modifier.size(16.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    repo.name.ifEmpty { repo.fullName },
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!repo.description.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    repo.description,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                repo.language?.let { LanguageDot(it) }
                MetaText("★ ${repo.stargazersCount} · Fork ${repo.forksCount}")
            }
        }
    }
}

/** 用户主页路由。 */
@Composable
fun UserProfileRoute(viewModel: AppViewModel, navController: NavHostController, login: String) {
    val userProfile by viewModel.userProfile.collectAsStateWithLifecycle()
    val userRepos by viewModel.userRepos.collectAsStateWithLifecycle()

    LaunchedEffect(login) { viewModel.loadUserProfile(login) }
    // 停留页面时每 60s 拉一次当前页面，有差异才增量更新
    PollRefresh { viewModel.loadUserProfile(login, force = true) }

    UserProfileScreen(
        login = login,
        user = userProfile.data,
        repos = userRepos.data,
        reposLoading = userRepos.loading,
        reposError = userRepos.error,
        loading = userProfile.loading,
        isRefreshing = userProfile.isRefreshing || userRepos.isRefreshing,
        error = userProfile.error,
        onRefresh = { viewModel.loadUserProfile(login, force = true) },
        onOpenRepo = { owner, repo -> navController.navigate(Routes.repo(owner, repo)) },
        onBack = { navController.popBackStack() },
    )
}
