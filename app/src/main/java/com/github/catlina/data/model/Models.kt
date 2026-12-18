package com.github.catlina.data.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// ---------- 用户 ----------

@Serializable
data class UserBrief(
    val login: String = "",
    val id: Long = 0,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
)

@Serializable
data class UserInfo(
    val login: String = "",
    val id: Long = 0,
    val name: String? = null,
    val company: String? = null,
    val blog: String? = null,
    val location: String? = null,
    val email: String? = null,
    val bio: String? = null,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("public_repos") val publicRepos: Int = 0,
    @SerialName("public_gists") val publicGists: Int = 0,
    val followers: Int = 0,
    val following: Int = 0,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
)

// ---------- 仓库 ----------

@Serializable
data class Repo(
    val id: Long = 0,
    val name: String = "",
    @SerialName("full_name") val fullName: String = "",
    val owner: UserBrief? = null,
    val description: String? = null,
    val private: Boolean = false,
    val fork: Boolean = false,
    /** Fork 仓库的源仓库（GitHub `parent` 字段）；非 Fork 时为 null。 */
    val parent: Repo? = null,
    val archived: Boolean = false,
    @SerialName("default_branch") val defaultBranch: String = "main",
    @SerialName("stargazers_count") val stargazersCount: Int = 0,
    @SerialName("watchers_count") val watchersCount: Int = 0,
    @SerialName("forks_count") val forksCount: Int = 0,
    @SerialName("open_issues_count") val openIssuesCount: Int = 0,
    val language: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("clone_url") val cloneUrl: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("pushed_at") val pushedAt: String? = null,
    @SerialName("size") val sizeKb: Int = 0,
) {
    val ownerLogin: String get() = owner?.login ?: fullName.substringBefore('/')
    val repoName: String get() = name.ifEmpty { fullName.substringAfter('/') }
}

// ---------- 分支 / 文件 ----------

/** 仓库贡献者（GET /repos/{owner}/{repo}/contributors）。 */
@Serializable
data class Contributor(
    val login: String = "",
    val id: Long = 0,
    @SerialName("avatar_url") val avatarUrl: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    val contributions: Int = 0,
)

@Serializable
data class Branch(
    val name: String = "",
    val commit: CommitRef? = null,
    @SerialName("protected") val isProtected: Boolean = false,
)

@Serializable
data class CommitRef(
    val sha: String = "",
    val url: String? = null,
)

@Serializable
data class Tag(
    val name: String = "",
    val commit: CommitRef? = null,
)

/** Git Trees API 的单个条目。 */
@Serializable
data class GitTreeEntry(
    val path: String = "",
    val mode: String = "",
    val type: String = "",
    val sha: String = "",
    val size: Long? = null,
    val url: String? = null,
) {
    val isDir: Boolean get() = type == "tree"
    val isFile: Boolean get() = type == "blob"
    val name: String get() = path.substringAfterLast('/')
}

@Serializable
data class GitTree(
    val sha: String = "",
    val url: String? = null,
    val truncated: Boolean = false,
    val tree: List<GitTreeEntry> = emptyList(),
)

/** Contents API 返回的条目（读取单文件时使用）。 */
@Serializable
data class ContentEntry(
    val type: String = "",
    val encoding: String? = null,
    val size: Long = 0,
    val name: String = "",
    val path: String = "",
    val content: String? = null,
    val sha: String = "",
    @SerialName("download_url") val downloadUrl: String? = null,
)

// ---------- Issue ----------

@Serializable
data class Label(
    val id: Long = 0,
    val name: String = "",
    val color: String = "",
    val description: String? = null,
)

@Serializable
data class Issue(
    val id: Long = 0,
    val number: Int = 0,
    val title: String = "",
    val body: String? = null,
    val state: String = "",
    val user: UserBrief? = null,
    val labels: List<Label> = emptyList(),
    val assignee: UserBrief? = null,
    val assignees: List<UserBrief> = emptyList(),
    val comments: Int = 0,
    val locked: Boolean = false,
    @SerialName("pull_request") val pullRequest: PullRequestMarker? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    /** 跨仓库搜索（/search/issues、/issues）时才有：`https://api.github.com/repos/{owner}/{repo}`。 */
    @SerialName("repository_url") val repositoryUrl: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("closed_at") val closedAt: String? = null,
) {
    val isPullRequest: Boolean get() = pullRequest != null

    /** 从 `repository_url` 解析 `owner/repo`（解析失败返回空串）。 */
    val repositoryFullName: String
        get() = repositoryUrl?.substringAfter("/repos/", "")?.trim('/') ?: ""
}

/** Issue 列表中用于区分 PR 的标记对象，字段值不重要。 */
@Serializable
data class PullRequestMarker(
    val url: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("merged_at") val mergedAt: String? = null,
)

// ---------- Pull Request ----------

@Serializable
data class PullRequest(
    val id: Long = 0,
    val number: Int = 0,
    val title: String = "",
    val body: String? = null,
    val state: String = "",
    val user: UserBrief? = null,
    val labels: List<Label> = emptyList(),
    val draft: Boolean = false,
    val merged: Boolean = false,
    @SerialName("mergeable") val mergeable: Boolean? = null,
    @SerialName("mergeable_state") val mergeableState: String? = null,
    val comments: Int = 0,
    @SerialName("commits") val commitCount: Int? = null,
    val additions: Int = 0,
    val deletions: Int = 0,
    @SerialName("changed_files") val changedFiles: Int = 0,
    val head: PullRef? = null,
    val base: PullRef? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("updated_at") val updatedAt: String? = null,
    @SerialName("closed_at") val closedAt: String? = null,
    @SerialName("merged_at") val mergedAt: String? = null,
)

@Serializable
data class PullRef(
    val label: String? = null,
    val ref: String? = null,
    val sha: String? = null,
    val user: UserBrief? = null,
)

// ---------- 搜索 ----------

@Serializable
data class SearchReposResponse(
    @SerialName("total_count") val totalCount: Int = 0,
    @SerialName("incomplete_results") val incompleteResults: Boolean = false,
    val items: List<Repo> = emptyList(),
)

@Serializable
data class SearchIssuesResponse(
    @SerialName("total_count") val totalCount: Int = 0,
    val items: List<Issue> = emptyList(),
)

@Serializable
data class SearchUsersResponse(
    @SerialName("total_count") val totalCount: Int = 0,
    val items: List<UserInfo> = emptyList(),
)

// ---------- 通知 ----------

@Serializable
data class Notification(
    val id: String = "",
    val unread: Boolean = false,
    val reason: String? = null,
    val subject: NotificationSubject? = null,
    val repository: Repo? = null,
    val updatedAt: String? = null,
    @SerialName("updated_at") val updatedAtSnake: String? = null,
) {
    val updated: String? get() = updatedAt ?: updatedAtSnake
}

@Serializable
data class NotificationSubject(
    val title: String = "",
    val url: String? = null,
    val type: String? = null,
)

// ---------- 评论 ----------

@Serializable
data class Comment(
    val id: Long = 0,
    val body: String? = null,
    val user: UserBrief? = null,
    @SerialName("created_at") val createdAt: String? = null,
    @SerialName("html_url") val htmlUrl: String? = null,
)
