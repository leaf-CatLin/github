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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.DeserializationStrategy
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * [GitHubApi] 的 OkHttp 实现。
 *
 * 设计要点：
 * - [baseUrl] 可配置（默认 [ApiClientFactory.DEFAULT_BASE_URL]），单测注入 MockWebServer 地址。
 * - [client] 可注入，默认复用进程级共享连接池。
 * - 所有调用都是 `suspend` 且可取消（取消时 `call.cancel()`，不会泄漏连接）。
 * - 状态码严格映射，见 [mapFailureStatus]。
 * - 响应头元信息（含 `X-OAuth-Scopes` 的「缺失 vs 空串」区分）记录在 [ResponseMeta]。
 */
class GitHubApiImpl(
    override var token: String? = null,
    baseUrl: String = ApiClientFactory.DEFAULT_BASE_URL,
    private val client: OkHttpClient = ApiClientFactory.sharedClient,
    private val json: Json = DEFAULT_JSON,
) : GitHubApi {

    /** 规范化过的根地址（去掉结尾 `/`）。无效地址回落到默认值，避免构造期崩溃。 */
    private val root: HttpUrl = baseUrl.trimEnd('/').toHttpUrlOrNull()
        ?: requireNotNull(ApiClientFactory.DEFAULT_BASE_URL.toHttpUrlOrNull())

    // region ---------- 用户 ----------

    override suspend fun getUser(): ApiResult<MetaPayload<UserInfo>> =
        fetchWithMeta(listOf(USER), UserInfo.serializer())

    override suspend fun getUserByLogin(login: String): ApiResult<UserInfo> =
        fetchOne(listOf(USERS, login), UserInfo.serializer())

    override suspend fun listUserRepos(login: String, page: Int, perPage: Int): ApiResult<List<Repo>> =
        fetchList(
            segments = listOf(USERS, login, REPOS),
            query = pageQuery(page, perPage) + mapOf("sort" to "updated"),
            itemSerializer = Repo.serializer(),
        )

    // endregion

    // region ---------- 仓库 ----------

    override suspend fun listMyRepos(page: Int, perPage: Int): ApiResult<List<Repo>> =
        fetchList(listOf(USER, REPOS), pageQuery(page, perPage), Repo.serializer())

    override suspend fun listStarred(page: Int, perPage: Int): ApiResult<List<Repo>> =
        fetchList(listOf(USER, STARRED), pageQuery(page, perPage), Repo.serializer())

    override suspend fun getRepo(owner: String, repo: String): ApiResult<Repo> =
        fetchOne(repoPath(owner, repo), Repo.serializer())

    override suspend fun listBranches(owner: String, repo: String): ApiResult<List<Branch>> =
        fetchList(repoPath(owner, repo, BRANCHES), pageQuery(1, MAX_PER_PAGE), Branch.serializer())

    override suspend fun listContributors(
        owner: String,
        repo: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<Contributor>> = fetchList(
        repoPath(owner, repo, CONTRIBUTORS),
        pageQuery(page, perPage),
        Contributor.serializer(),
    )

    override suspend fun getTree(
        owner: String,
        repo: String,
        branch: String,
        recursive: Boolean,
    ): ApiResult<GitTree> {
        val query = if (recursive) mapOf("recursive" to "1") else emptyMap()
        return fetchOne(repoPath(owner, repo, GIT, TREES, branch), GitTree.serializer(), query)
    }

    override suspend fun getContents(
        owner: String,
        repo: String,
        path: String,
        ref: String?,
    ): ApiResult<List<ContentEntry>> {
        // Contents API 对目录返回数组、对单文件返回对象，这里统一成 List<ContentEntry>。
        val query = if (ref.isNullOrBlank()) emptyMap() else mapOf("ref" to ref)
        val segments = repoPath(owner, repo, CONTENTS) + path.split('/').filter { it.isNotEmpty() }
        return when (val raw = perform(segments, query)) {
            is RawCall.Ok -> parseContentsBody(raw.body)
            is RawCall.Failed -> raw.result
        }
    }

    // endregion

    // region ---------- 仓库写操作 ----------

    override suspend fun updateRepo(
        owner: String,
        repo: String,
        name: String?,
        description: String?,
        private: Boolean?,
        archived: Boolean?,
    ): ApiResult<Repo> {
        val payload = buildJsonObject {
            name?.let { put("name", it) }
            description?.let { put("description", it) }
            private?.let { put("private", it) }
            archived?.let { put("archived", it) }
        }.toString()
        return when (val raw = perform(repoPath(owner, repo), method = "PATCH", body = payload)) {
            is RawCall.Ok -> decodeBody(raw, Repo.serializer())
            is RawCall.Failed -> raw.result
        }
    }

    override suspend fun deleteRepo(owner: String, repo: String): ApiResult<Unit> =
        when (val raw = perform(repoPath(owner, repo), method = "DELETE")) {
            is RawCall.Ok -> ApiResult.Success(Unit)
            is RawCall.Failed -> raw.result
        }

    override suspend fun isRepoStarred(owner: String, repo: String): Boolean? =
        when (val raw = perform(listOf(USER, STARRED, owner, repo))) {
            is RawCall.Ok -> true
            is RawCall.Failed -> if (raw.statusCode == HTTP_NOT_FOUND) false else null
        }

    override suspend fun starRepo(owner: String, repo: String, starred: Boolean): ApiResult<Unit> =
        when (val raw = perform(listOf(USER, STARRED, owner, repo), method = if (starred) "PUT" else "DELETE")) {
            is RawCall.Ok -> ApiResult.Success(Unit)
            is RawCall.Failed -> raw.result
        }

    override suspend fun isRepoWatching(owner: String, repo: String): Boolean? =
        when (val raw = perform(repoPath(owner, repo, SUBSCRIPTION))) {
            is RawCall.Ok -> true
            is RawCall.Failed -> if (raw.statusCode == HTTP_NOT_FOUND) false else null
        }

    override suspend fun watchRepo(owner: String, repo: String, watching: Boolean): ApiResult<Unit> =
        when (
            val raw = perform(
                repoPath(owner, repo, SUBSCRIPTION),
                method = if (watching) "PUT" else "DELETE",
                body = if (watching) """{"subscribed":true}""" else null,
            )
        ) {
            is RawCall.Ok -> ApiResult.Success(Unit)
            is RawCall.Failed -> raw.result
        }

    override suspend fun forkRepo(owner: String, repo: String): ApiResult<Repo> =
        when (val raw = perform(repoPath(owner, repo, FORKS), method = "POST")) {
            is RawCall.Ok -> decodeBody(raw, Repo.serializer())
            is RawCall.Failed -> raw.result
        }

    override suspend fun createIssue(owner: String, repo: String, title: String, body: String): ApiResult<Issue> {
        val payload = buildJsonObject {
            put("title", title)
            put("body", body)
        }.toString()
        return when (val raw = perform(repoPath(owner, repo, ISSUES), method = "POST", body = payload)) {
            is RawCall.Ok -> decodeBody(raw, Issue.serializer())
            is RawCall.Failed -> raw.result
        }
    }

    override suspend fun createPull(
        owner: String,
        repo: String,
        title: String,
        body: String,
        head: String,
        base: String,
    ): ApiResult<PullRequest> {
        val payload = buildJsonObject {
            put("title", title)
            put("body", body)
            put("head", head)
            put("base", base)
        }.toString()
        return when (val raw = perform(repoPath(owner, repo, PULLS), method = "POST", body = payload)) {
            is RawCall.Ok -> decodeBody(raw, PullRequest.serializer())
            is RawCall.Failed -> raw.result
        }
    }

    override suspend fun updateUser(
        name: String?,
        bio: String?,
        company: String?,
        location: String?,
        blog: String?,
    ): ApiResult<UserInfo> {
        val payload = buildJsonObject {
            name?.let { put("name", it) }
            bio?.let { put("bio", it) }
            company?.let { put("company", it) }
            location?.let { put("location", it) }
            blog?.let { put("blog", it) }
        }.toString()
        return when (val raw = perform(listOf(USER), method = "PATCH", body = payload)) {
            is RawCall.Ok -> decodeBody(raw, UserInfo.serializer())
            is RawCall.Failed -> raw.result
        }
    }

    // endregion

    // region ---------- Issue ----------

    override suspend fun listIssues(
        owner: String,
        repo: String,
        state: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<Issue>> = fetchList(
        segments = repoPath(owner, repo, ISSUES),
        query = pageQuery(page, perPage) + mapOf("state" to state),
        itemSerializer = Issue.serializer(),
    )

    override suspend fun getIssue(owner: String, repo: String, number: Int): ApiResult<Issue> =
        fetchOne(repoPath(owner, repo, ISSUES, number.toString()), Issue.serializer())

    override suspend fun listIssueComments(owner: String, repo: String, number: Int): ApiResult<List<Comment>> =
        fetchList(
            segments = repoPath(owner, repo, ISSUES, number.toString(), COMMENTS),
            query = pageQuery(1, MAX_PER_PAGE),
            itemSerializer = Comment.serializer(),
        )

    // endregion

    // region ---------- Pull Request ----------

    override suspend fun listPulls(
        owner: String,
        repo: String,
        state: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<PullRequest>> = fetchList(
        segments = repoPath(owner, repo, PULLS),
        query = pageQuery(page, perPage) + mapOf("state" to state),
        itemSerializer = PullRequest.serializer(),
    )

    override suspend fun getPull(owner: String, repo: String, number: Int): ApiResult<PullRequest> =
        fetchOne(repoPath(owner, repo, PULLS, number.toString()), PullRequest.serializer())

    override suspend fun listPullComments(owner: String, repo: String, number: Int): ApiResult<List<Comment>> =
        fetchList(
            segments = repoPath(owner, repo, PULLS, number.toString(), COMMENTS),
            query = pageQuery(1, MAX_PER_PAGE),
            itemSerializer = Comment.serializer(),
        )

    // endregion

    // region ---------- 搜索 ----------

    override suspend fun searchRepos(query: String, page: Int): ApiResult<SearchReposResponse> =
        fetchOne(listOf(SEARCH, REPOSITORIES), SearchReposResponse.serializer(), searchQuery(query, page))

    override suspend fun searchIssues(query: String, page: Int): ApiResult<SearchIssuesResponse> =
        fetchOne(listOf(SEARCH, "issues"), SearchIssuesResponse.serializer(), searchQuery(query, page))

    override suspend fun searchUsers(query: String, page: Int): ApiResult<SearchUsersResponse> =
        fetchOne(listOf(SEARCH, USERS), SearchUsersResponse.serializer(), searchQuery(query, page))

    // endregion

    // region ---------- 通知 ----------

    override suspend fun listNotifications(): ApiResult<List<Notification>> =
        fetchList(listOf(NOTIFICATIONS), pageQuery(1, MAX_PER_PAGE), Notification.serializer())

    // endregion

    // region ---------- 权限探针 ----------

    /**
     * 对某能力发一次「最小代价只读请求」，用状态码判定权限：
     *
     * - 2xx             -> `true`  （有权限）
     * - 403 / 404       -> `false` （明确无权限）
     * - 其它 / 网络异常  -> `null`  （无法判定，上层不应据此隐藏功能）
     *
     * 写权限（[Permission.ISSUE_WRITE] / [Permission.PR_WRITE]）无法用只读请求安全判定，
     * 一律返回 `null`，由上层按 classic scope 通道推断。
     *
     * 需要仓库上下文的能力（ISSUE_READ / PR_READ）在没有 owner+repo 时返回 `null`；
     * REPO_READ 在无仓库上下文时退化为「列出我的一个仓库」。
     */
    override suspend fun probePermission(
        permission: Permission,
        owner: String?,
        repo: String?,
    ): Boolean? {
        val hasRepo = !owner.isNullOrBlank() && !repo.isNullOrBlank()
        val firstPage: Map<String, String?> = mapOf("per_page" to "1")

        val segments: List<String>
        val query: Map<String, String?>

        when (permission) {
            Permission.REPO_READ -> {
                // 有仓库上下文探测该仓库；否则退化为「列出我的一个仓库」。
                segments = if (hasRepo) repoPath(owner!!, repo!!) else listOf(USER, REPOS)
                query = firstPage
            }

            Permission.ISSUE_READ -> {
                if (!hasRepo) return null
                segments = repoPath(owner!!, repo!!, ISSUES)
                query = firstPage
            }

            Permission.PR_READ -> {
                if (!hasRepo) return null
                segments = repoPath(owner!!, repo!!, PULLS)
                query = firstPage
            }

            // 写权限不可安全探测（只读探针判不出写权限，写探针会污染数据）。
            Permission.ISSUE_WRITE, Permission.PR_WRITE -> return null

            Permission.USER_READ -> {
                segments = listOf(USER)
                query = emptyMap()
            }

            Permission.SEARCH -> {
                segments = listOf(SEARCH, REPOSITORIES)
                query = mapOf("q" to "test", "per_page" to "1")
            }

            Permission.NOTIFICATION_READ -> {
                segments = listOf(NOTIFICATIONS)
                query = firstPage
            }

            Permission.STAR_READ -> {
                segments = listOf(USER, STARRED)
                query = firstPage
            }
        }

        return when (val raw = perform(segments, query)) {
            is RawCall.Ok -> if (raw.statusCode in 200..299) true else null
            // RawCall.Failed 覆盖非 2xx 与网络异常。
            //
            // 关键：403 只有在「不是限流」时才等于无权限。被限流的 403 是临时状态，
            // 若误判成 false，UI 会把该功能永久隐藏，配额恢复后也不会回来 —— 必须返回 null。
            is RawCall.Failed -> when {
                raw.result is ApiResult.RateLimited -> null
                // 429 无论头怎么给都属于「稍后重试」，不能判定为无权限。
                raw.statusCode == HTTP_TOO_MANY_REQUESTS -> null
                raw.statusCode == HTTP_FORBIDDEN || raw.statusCode == HTTP_NOT_FOUND -> false
                else -> null
            }
        }
    }

    // endregion

    // region ---------- HTTP 执行 ----------

    /** 单次 HTTP 调用的原始结果：2xx 的原始体与元信息，或已映射好的失败结果。 */
    private sealed class RawCall {
        class Ok(val statusCode: Int, val body: String, val meta: ResponseMeta) : RawCall()

        /** 非 2xx 或网络异常。[result] 是按严格规则映射好的失败结果。 */
        class Failed(val statusCode: Int, val meta: ResponseMeta, val result: ApiResult<Nothing>) : RawCall()
    }

    /** 发一次请求。路径段逐个 [HttpUrl.Builder.addPathSegment] 编码，`/` 由调用方先拆开。 */
    private suspend fun perform(
        segments: List<String>,
        query: Map<String, String?> = emptyMap(),
        method: String = "GET",
        body: String? = null,
    ): RawCall {
        val request = buildRequest(buildUrl(segments, query), method, body)
        return try {
            client.newCall(request).await().use { it.toRawCall() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            RawCall.Failed(NETWORK_ERROR_STATUS, ResponseMeta(), ApiResult.NetworkError(e.message ?: "网络请求失败"))
        }
    }

    private fun buildUrl(segments: List<String>, query: Map<String, String?>): HttpUrl {
        val builder = root.newBuilder()
        segments.filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        query.forEach { (key, value) -> if (value != null) builder.addQueryParameter(key, value) }
        return builder.build()
    }

    private fun buildRequest(url: HttpUrl, method: String = "GET", body: String? = null): Request {
        // OkHttp 要求 POST / PUT / PATCH 必须带 body；PUT 没有 body 时用空体。
        val requestBody = when {
            body != null -> body.toRequestBody(JSON_MEDIA_TYPE)
            method == "GET" || method == "HEAD" || method == "DELETE" -> null
            else -> ByteArray(0).toRequestBody(null)
        }
        return Request.Builder()
            .url(url)
            .method(method, requestBody)
            .header("Accept", ACCEPT_JSON)
            .header("X-GitHub-Api-Version", API_VERSION)
            .header("User-Agent", USER_AGENT)
            .apply { token?.takeIf { it.isNotBlank() }?.let { header("Authorization", "Bearer $it") } }
            .build()
    }

    private fun Response.toRawCall(): RawCall {
        val meta = toMeta()
        val bodyText = body.string()
        return if (code in 200..299) {
            RawCall.Ok(code, bodyText, meta)
        } else {
            RawCall.Failed(code, meta, mapFailureStatus(code, meta))
        }
    }

    /**
     * 响应头 -> [ResponseMeta]。
     *
     * 关键细节：`X-OAuth-Scopes` 存在「存在但为空串」与「完全缺失」两种情形，语义不同：
     * - classic PAT 无任何 scope 时，该头存在、值为空串 -> hasOAuthScopesHeader = true；
     * - fine-grained PAT 根本不发该头 -> `headers.get` 返回 null -> hasOAuthScopesHeader = false。
     *
     * 上层据此选择「按 scope 映射」还是「逐能力探针兜底」，所以这里必须用
     * `headers.get(...)` 的 null / "" 区分，绝不能用 `orEmpty()` 把两者合并。
     */
    private fun Response.toMeta(): ResponseMeta {
        val oauthScopesHeader: String? = headers.get(HEADER_OAUTH_SCOPES)
        val acceptedScopesHeader: String? = headers.get(HEADER_ACCEPTED_OAUTH_SCOPES)
        return ResponseMeta(
            statusCode = code,
            scopes = parseScopes(oauthScopesHeader),
            acceptedScopes = parseScopes(acceptedScopesHeader),
            rateLimitRemaining = headers.get(HEADER_RATE_REMAINING)?.trim()?.toIntOrNull() ?: -1,
            rateLimitReset = headers.get(HEADER_RATE_RESET)?.trim()?.toLongOrNull() ?: 0L,
            hasOAuthScopesHeader = oauthScopesHeader != null,
        )
    }

    /**
     * 严格状态码映射（任务规格）：
     *
     * - 200 / 201 / 204 -> Success（由 [toRawCall] 分流）
     * - 401             -> Unauthorized
     * - 403 / 429 且 `X-RateLimit-Remaining == 0` -> RateLimited(reset, remaining)
     * - 403 / 429 其它              -> NoPermission
     * - 404                        -> HttpError(404)
     * - 其它                        -> HttpError(code)
     * - IOException                -> NetworkError
     *
     * 403 的判定顺序很关键：剩余配额为 0 才是限流，否则是权限不足——两者 UI 处理完全不同。
     */
    private fun mapFailureStatus(statusCode: Int, meta: ResponseMeta): ApiResult<Nothing> = when (statusCode) {
        HTTP_UNAUTHORIZED -> ApiResult.Unauthorized()

        HTTP_FORBIDDEN, HTTP_TOO_MANY_REQUESTS -> if (meta.rateLimitRemaining == 0) {
            ApiResult.RateLimited(
                resetEpochSec = meta.rateLimitReset,
                remaining = meta.rateLimitRemaining.coerceAtLeast(0),
            )
        } else {
            ApiResult.NoPermission()
        }

        HTTP_NOT_FOUND -> ApiResult.HttpError(HTTP_NOT_FOUND, "资源不存在")
        else -> ApiResult.HttpError(statusCode, "HTTP $statusCode")
    }

    /** 逗号分隔的 scope 头 -> 集合。null 与空串都解析为空集（是否「存在」看 hasOAuthScopesHeader）。 */
    private fun parseScopes(raw: String?): Set<String> = raw
        ?.split(',')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() }
        ?.toSet()
        ?: emptySet()

    // endregion

    // region ---------- 响应解析 ----------

    private suspend fun <T> fetchOne(
        segments: List<String>,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String?> = emptyMap(),
    ): ApiResult<T> = when (val raw = perform(segments, query)) {
        is RawCall.Ok -> decodeBody(raw, deserializer)
        is RawCall.Failed -> raw.result
    }

    private suspend fun <T> fetchWithMeta(
        segments: List<String>,
        deserializer: DeserializationStrategy<T>,
        query: Map<String, String?> = emptyMap(),
    ): ApiResult<MetaPayload<T>> = when (val raw = perform(segments, query)) {
        is RawCall.Ok -> when (val decoded = decodeBody(raw, deserializer)) {
            is ApiResult.Success -> ApiResult.Success(MetaPayload(decoded.data, raw.meta))
            is ApiResult.NoPermission -> decoded
            is ApiResult.RateLimited -> decoded
            is ApiResult.Unauthorized -> decoded
            is ApiResult.NetworkError -> decoded
            is ApiResult.HttpError -> decoded
        }
        is RawCall.Failed -> raw.result
    }

    /** 列表接口：空响应体（如 204）视为空列表，避免上层把「没有数据」当错误。 */
    private suspend fun <T> fetchList(
        segments: List<String>,
        query: Map<String, String?>,
        itemSerializer: KSerializer<T>,
    ): ApiResult<List<T>> = when (val raw = perform(segments, query)) {
        is RawCall.Ok -> if (raw.body.isBlank()) {
            ApiResult.Success(emptyList())
        } else {
            decodeBody(raw, ListSerializer(itemSerializer))
        }
        is RawCall.Failed -> raw.result
    }

    private fun <T> decodeBody(raw: RawCall.Ok, deserializer: DeserializationStrategy<T>): ApiResult<T> = try {
        ApiResult.Success(json.decodeFromString(deserializer, raw.body))
    } catch (e: SerializationException) {
        ApiResult.HttpError(raw.statusCode, "响应解析失败: ${e.message ?: "无法解析 JSON"}")
    } catch (e: IllegalArgumentException) {
        ApiResult.HttpError(raw.statusCode, "响应解析失败: ${e.message ?: "无法解析 JSON"}")
    }

    /** Contents API：目录返回数组、单文件返回对象，统一成 `List<ContentEntry>`。 */
    private fun parseContentsBody(body: String): ApiResult<List<ContentEntry>> = try {
        val element: JsonElement = json.parseToJsonElement(body)
        val entries: List<ContentEntry> = when (element) {
            is JsonArray -> json.decodeFromJsonElement(ListSerializer(ContentEntry.serializer()), element)
            is JsonObject -> listOf(json.decodeFromJsonElement(ContentEntry.serializer(), element))
            JsonNull -> emptyList()
            else -> emptyList()
        }
        ApiResult.Success(entries)
    } catch (e: SerializationException) {
        ApiResult.HttpError(HTTP_OK, "响应解析失败: ${e.message ?: "无法解析 contents"}")
    } catch (e: IllegalArgumentException) {
        ApiResult.HttpError(HTTP_OK, "响应解析失败: ${e.message ?: "无法解析 contents"}")
    }

    // endregion

    // region ---------- 路径 / 参数工具 ----------

    /** `repos/{owner}/{repo}/...` 前缀 + 额外子资源段。 */
    private fun repoPath(owner: String, repo: String, vararg rest: String): List<String> =
        listOf(REPOS, owner, repo) + rest

    private fun pageQuery(page: Int, perPage: Int): Map<String, String?> = mapOf(
        "page" to page.coerceAtLeast(1).toString(),
        "per_page" to perPage.coerceIn(1, MAX_PER_PAGE).toString(),
    )

    private fun searchQuery(query: String, page: Int): Map<String, String?> = mapOf(
        "q" to query,
        "page" to page.coerceAtLeast(1).toString(),
        "per_page" to DEFAULT_PER_PAGE.toString(),
    )

    // endregion

    companion object {
        /** 宽松解析：GitHub 会不断加字段，个别字段可能为 null 或类型漂移。 */
        val DEFAULT_JSON: Json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            coerceInputValues = true
            explicitNulls = false
        }

        const val USER_AGENT: String = "catlina-github-android"
        const val ACCEPT_JSON: String = "application/vnd.github+json"
        const val API_VERSION: String = "2022-11-28"

        const val HEADER_OAUTH_SCOPES: String = "X-OAuth-Scopes"
        const val HEADER_ACCEPTED_OAUTH_SCOPES: String = "X-Accepted-OAuth-Scopes"
        const val HEADER_RATE_REMAINING: String = "X-RateLimit-Remaining"
        const val HEADER_RATE_RESET: String = "X-RateLimit-Reset"

        const val DEFAULT_PER_PAGE: Int = 30
        const val MAX_PER_PAGE: Int = 100

        private const val HTTP_OK = 200
        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_NOT_FOUND = 404
        private const val HTTP_TOO_MANY_REQUESTS = 429

        /** 网络异常的伪状态码：仅内部判定用，不暴露给上层。 */
        const val NETWORK_ERROR_STATUS: Int = -1

        // 路径常量（避免各处硬编码字符串拼写不一致）。
        internal const val USER = "user"
        internal const val USERS = "users"
        internal const val REPOS = "repos"
        internal const val STARRED = "starred"
        internal const val BRANCHES = "branches"
        internal const val CONTRIBUTORS = "contributors"
        internal const val SUBSCRIPTION = "subscription"
        internal const val FORKS = "forks"
        internal const val COMMENTS = "comments"
        internal const val CONTENTS = "contents"
        internal const val GIT = "git"
        internal const val TREES = "trees"
        internal const val ISSUES = "issues"
        internal const val PULLS = "pulls"
        internal const val NOTIFICATIONS = "notifications"
        internal const val SEARCH = "search"
        internal const val REPOSITORIES = "repositories"

        /** 便捷工厂。 */
        fun create(
            token: String? = null,
            baseUrl: String = ApiClientFactory.DEFAULT_BASE_URL,
            client: OkHttpClient = ApiClientFactory.sharedClient,
        ): GitHubApiImpl = GitHubApiImpl(token = token, baseUrl = baseUrl, client = client)
    }
}

/** JSON 请求体媒体类型（写操作 POST / PATCH / PUT 用）。 */
private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

/** 发起 OkHttp 调用并挂起等待；协程取消时中止底层 call，避免泄漏连接。 */
private suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { runCatching { cancel() } }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) {
                continuation.resume(response)
            } else {
                // 协程已取消：必须手动关闭响应体，否则连接泄漏。
                response.close()
            }
        }
    })
}
