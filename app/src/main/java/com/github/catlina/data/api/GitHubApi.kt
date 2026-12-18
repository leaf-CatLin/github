package com.github.catlina.data.api

import com.github.catlina.data.auth.Permission
import com.github.catlina.data.model.Branch
import com.github.catlina.data.model.Comment
import com.github.catlina.data.model.ContentEntry
import com.github.catlina.data.model.Contributor
import com.github.catlina.data.model.GitTree
import com.github.catlina.data.model.Issue
import com.github.catlina.data.model.Notification
import com.github.catlina.data.model.PullRequest
import com.github.catlina.data.model.Repo
import com.github.catlina.data.model.SearchIssuesResponse
import com.github.catlina.data.model.SearchReposResponse
import com.github.catlina.data.model.SearchUsersResponse
import com.github.catlina.data.model.UserInfo

/**
 * GitHub REST API 抽象。
 *
 * 所有实现都必须：
 * - 用当前 [token] 鉴权（Bearer 头）
 * - 把 HTTP 状态映射为 [ApiResult]：
 *   401 -> Unauthorized；403/429 + rateLimitRemaining==0 -> RateLimited；
 *   403/404 且为权限探测场景 -> NoPermission；其它 -> HttpError
 * - 通过 [MetaPayload] 回传响应头（供权限探测 / 限流 UI 使用）
 */
interface GitHubApi {

    /** 当前使用的 token。 */
    var token: String?

    // ---------- 用户 ----------
    suspend fun getUser(): ApiResult<MetaPayload<UserInfo>>
    suspend fun getUserByLogin(login: String): ApiResult<UserInfo>

    /** 某个用户的公开仓库（用户主页展示，按最近更新排序）。 */
    suspend fun listUserRepos(login: String, page: Int = 1, perPage: Int = 30): ApiResult<List<Repo>>

    // ---------- 仓库 ----------
    suspend fun listMyRepos(page: Int, perPage: Int = 30): ApiResult<List<Repo>>
    suspend fun listStarred(page: Int, perPage: Int = 30): ApiResult<List<Repo>>
    suspend fun getRepo(owner: String, repo: String): ApiResult<Repo>
    suspend fun listBranches(owner: String, repo: String): ApiResult<List<Branch>>
    /** 仓库贡献者（按贡献数降序，分页；每页最多 100）。 */
    suspend fun listContributors(owner: String, repo: String, page: Int = 1, perPage: Int = 100): ApiResult<List<Contributor>>
    suspend fun getTree(owner: String, repo: String, branch: String, recursive: Boolean = true): ApiResult<GitTree>
    suspend fun getContents(owner: String, repo: String, path: String, ref: String?): ApiResult<List<ContentEntry>>

    // ---------- Issue ----------
    suspend fun listIssues(owner: String, repo: String, state: String, page: Int, perPage: Int = 30): ApiResult<List<Issue>>
    suspend fun getIssue(owner: String, repo: String, number: Int): ApiResult<Issue>
    suspend fun listIssueComments(owner: String, repo: String, number: Int): ApiResult<List<Comment>>

    // ---------- Pull Request ----------
    suspend fun listPulls(owner: String, repo: String, state: String, page: Int, perPage: Int = 30): ApiResult<List<PullRequest>>
    suspend fun getPull(owner: String, repo: String, number: Int): ApiResult<PullRequest>
    suspend fun listPullComments(owner: String, repo: String, number: Int): ApiResult<List<Comment>>

    // ---------- 搜索 ----------
    suspend fun searchRepos(query: String, page: Int = 1): ApiResult<SearchReposResponse>
    suspend fun searchIssues(query: String, page: Int = 1): ApiResult<SearchIssuesResponse>
    suspend fun searchUsers(query: String, page: Int = 1): ApiResult<SearchUsersResponse>

    // ---------- 通知 ----------
    suspend fun listNotifications(): ApiResult<List<Notification>>

    // ---------- 权限探针 ----------
    /**
     * 对某个能力发一次最小代价请求，用于 fine-grained PAT 的能力探测。
     * 返回 true = 有权限，false = 明确无权限，null = 无法判定（网络错误等）。
     */
    suspend fun probePermission(permission: Permission, owner: String?, repo: String?): Boolean?
}
