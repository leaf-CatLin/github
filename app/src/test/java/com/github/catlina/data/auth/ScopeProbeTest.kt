package com.github.catlina.data.auth

import com.github.catlina.data.api.ApiResult
import com.github.catlina.data.api.GitHubApi
import com.github.catlina.data.api.GitHubApiImpl
import com.github.catlina.data.api.MetaPayload
import com.github.catlina.data.api.ResponseMeta
import com.github.catlina.data.cache.CacheLayout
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
import com.github.catlina.data.util.MutableClock
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * [ScopeProbe] 单测 —— 覆盖双通道权限探测。
 *
 * 两类测试：
 * 1. **真实 HTTP 通道**（[MockWebServer] + [GitHubApiImpl]）：验证
 *    「响应头带 `X-OAuth-Scopes` → 按 scope 映射」与「无该头 → 走能力探针」的分流
 *    确实由线上代码驱动，而不是测试自己模拟出来的。
 * 2. **可编程 fake**（[FakeGitHubApi]）：精确控制每个探针返回 true/false/null，
 *    覆盖 403/404 判定与「部分能力无法探测」的边界。
 *
 * 用 `runBlocking` 而非 `runTest`：这里的等待来自真实网络 I/O（OkHttp 回调线程），
 * 不涉及虚拟时间，用真实阻塞更直观也不会和测试调度器语义打架。
 *
 * 使用 `@Config(sdk = [34])`：本机只有 Java 17，SDK 36 的 Robolectric 需要 Java 21。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ScopeProbeTest {

    private lateinit var server: MockWebServer
    private lateinit var root: File
    private lateinit var clock: MutableClock
    private lateinit var api: GitHubApiImpl
    private lateinit var probe: ScopeProbe

    private val tokenClassic = "ghp_1234567890abcdefghijklmnopqrstuvwxyz"
    private val tokenFine =
        "github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
    private val tokenId = TokenId.of(tokenClassic)

    private val userJson = """
        {"login":"octocat","id":583231,"name":"The Octocat",
         "avatar_url":"https://avatars.example/u/583231","public_repos":8,"followers":100}
    """.trimIndent()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        root = File(RuntimeEnvironment.getApplication().filesDir, "probe_test_${System.nanoTime()}")
            .also { it.mkdirs() }
        clock = MutableClock(1_700_000_000_000L)
        api = GitHubApiImpl(baseUrl = server.url("/").toString())
        probe = ScopeProbe(api = api, root = root, clock = clock)
    }

    @After
    fun tearDown() {
        runCatching { server.shutdown() }
        root.deleteRecursively()
    }

    // ---------------------------------------------------------------- 造响应

    /** `/user` 响应；[scopesHeader] 传 null 表示「没有 X-OAuth-Scopes 头」（fine-grained PAT 的特征）。 */
    private fun userResponse(scopesHeader: String?): MockResponse {
        val r = MockResponse()
            .setResponseCode(200)
            .setHeader("Content-Type", "application/json")
            .setBody(userJson)
        if (scopesHeader != null) r.setHeader("X-OAuth-Scopes", scopesHeader)
        return r
    }

    private fun enqueueUser(scopesHeader: String? = null) {
        server.enqueue(userResponse(scopesHeader))
    }

    /**
     * 按路径分派：`/user` 返回用户 JSON（可选 scope 头），其它探针路径按 [codes] 返回状态码。
     *
     * 用 Dispatcher 而不是 enqueue：探针会发多次请求，enqueue 队列耗尽后会阻塞等待。
     */
    private fun dispatchByPath(
        userScopesHeader: String?,
        codes: Map<String, Int>,
    ) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val path = request.path.orEmpty().substringBefore('?')
                if (path == "/user") return userResponse(userScopesHeader)

                val key = when {
                    path.endsWith("/issues") -> "issues"
                    path.endsWith("/pulls") -> "pulls"
                    path == "/notifications" -> "notifications"
                    path == "/user/starred" -> "starred"
                    path.startsWith("/search/") -> "search"
                    path.startsWith("/repos/") -> "repos"
                    else -> "user"
                }
                val code = codes[key] ?: 200
                return MockResponse()
                    .setResponseCode(code)
                    .setHeader("Content-Type", "application/json")
                    .setBody(if (code == 200) "[]" else "{\"message\":\"denied\"}")
            }
        }
    }

    // ---------------------------------------------------------------- 通道①：classic PAT

    @Test
    fun `classic pat with repo scope grants repo domain permissions`() = runBlocking {
        enqueueUser(scopesHeader = "repo, read:user")

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)

        assertTrue("探测应成功", result.isOk)
        assertEquals("octocat", result.user?.login)

        val granted = result.permissions.granted
        assertTrue("repo 应授予 REPO_READ", Permission.REPO_READ in granted)
        assertTrue("repo 应授予 ISSUE_READ", Permission.ISSUE_READ in granted)
        assertTrue("repo 应授予 ISSUE_WRITE", Permission.ISSUE_WRITE in granted)
        assertTrue("repo 应授予 PR_READ", Permission.PR_READ in granted)
        assertTrue("repo 应授予 PR_WRITE", Permission.PR_WRITE in granted)
        assertTrue("repo 应授予 NOTIFICATION_READ", Permission.NOTIFICATION_READ in granted)
        assertTrue("repo 应授予 STAR_READ", Permission.STAR_READ in granted)
        assertTrue("read:user 应授予 USER_READ", Permission.USER_READ in granted)
        assertTrue("SEARCH 应兜底授予", Permission.SEARCH in granted)

        assertTrue("探测已完成", result.permissions.resolved)
        assertEquals(TokenKind.CLASSIC, result.permissions.tokenKind)
        assertEquals(setOf("repo", "read:user"), result.permissions.scopes)

        // classic PAT 零额外请求：只有 GET /user 这一次
        assertEquals("classic PAT 不应发探针请求", 1, server.requestCount)
    }

    @Test
    fun `classic pat with public_repo only also grants repo domain`() = runBlocking {
        enqueueUser(scopesHeader = "public_repo")

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)
        val granted = result.permissions.granted

        assertTrue(Permission.REPO_READ in granted)
        assertTrue(Permission.ISSUE_READ in granted)
        assertTrue(Permission.ISSUE_WRITE in granted)
        assertTrue(Permission.PR_READ in granted)
        assertTrue(Permission.PR_WRITE in granted)
        assertTrue(Permission.STAR_READ in granted)
    }

    @Test
    fun `classic pat with minimal scope hides write capabilities`() = runBlocking {
        // 只有 read:user：没有 repo 域 -> 代码/Issue/PR/通知/Star 都不该授予
        enqueueUser(scopesHeader = "read:user")

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)
        val granted = result.permissions.granted

        assertTrue("read:user 授予 USER_READ", Permission.USER_READ in granted)
        assertTrue("SEARCH 兜底授予", Permission.SEARCH in granted)
        assertFalse("无 repo scope 不应授予 REPO_READ", Permission.REPO_READ in granted)
        assertFalse("无 repo scope 不应授予 ISSUE_READ", Permission.ISSUE_READ in granted)
        assertFalse("无 repo scope 不应授予 ISSUE_WRITE", Permission.ISSUE_WRITE in granted)
        assertFalse("无 repo scope 不应授予 PR_READ", Permission.PR_READ in granted)
        assertFalse("无 repo scope 不应授予 PR_WRITE", Permission.PR_WRITE in granted)
        assertFalse("无 repo scope 不应授予 STAR_READ", Permission.STAR_READ in granted)

        // 需求①的落地：UI 据此隐藏入口
        assertTrue("探测完成后应判定 REPO_READ 被拒绝", result.permissions.isDenied(Permission.REPO_READ))
        assertFalse("USER_READ 不应被判拒绝", result.permissions.isDenied(Permission.USER_READ))
    }

    @Test
    fun `empty scope header is still treated as present`() = runBlocking {
        // classic PAT 无任何 scope 时，头存在但值为空串 —— 与「头缺失」语义不同
        enqueueUser(scopesHeader = "")

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)
        val granted = result.permissions.granted

        assertTrue("能读 /user 就证明 USER_READ", Permission.USER_READ in granted)
        assertTrue(Permission.SEARCH in granted)
        assertFalse(Permission.REPO_READ in granted)
        assertTrue(result.permissions.resolved)
        assertEquals("空 scope 头解析为空集", emptySet<String>(), result.permissions.scopes)
        // 因为走的是 scope 通道，不该发探针
        assertEquals(1, server.requestCount)
    }

    // ---------------------------------------------------------------- 通道②：fine-grained PAT

    @Test
    fun `fine grained pat without scopes header falls back to probes`() = runBlocking {
        // 无 X-OAuth-Scopes 头 -> 必须走探针通道（多次请求）
        dispatchByPath(userScopesHeader = null, codes = emptyMap())

        val result = probe.probe(
            tokenId = TokenId.of(tokenFine),
            token = tokenFine,
            owner = "octocat",
            repo = "hello-world",
        )

        assertTrue("探测应成功", result.isOk)
        assertEquals(TokenKind.FINE_GRAINED, result.permissions.tokenKind)
        assertEquals("fine-grained PAT 没有 scope 概念", emptySet<String>(), result.permissions.scopes)
        assertTrue("探针通道应发多于 1 次请求，实际 ${server.requestCount}", server.requestCount > 1)
    }

    @Test
    fun `probe treats 403 and 404 as denied and 200 as granted`() = runBlocking {
        dispatchByPath(
            userScopesHeader = null,
            codes = mapOf(
                "user" to 200,
                "repos" to 200,
                "issues" to 403,          // 明确无权限
                "pulls" to 404,           // 明确无权限
                "starred" to 200,
                "notifications" to 403,
                "search" to 200,
            ),
        )

        val result = probe.probe(
            tokenId = TokenId.of(tokenFine),
            token = tokenFine,
            owner = "octocat",
            repo = "hello-world",
        )
        val granted = result.permissions.granted

        assertTrue(Permission.USER_READ in granted)
        assertTrue(Permission.REPO_READ in granted)
        assertTrue(Permission.STAR_READ in granted)
        assertTrue(Permission.SEARCH in granted)
        assertFalse("403 应判定无 ISSUE_READ", Permission.ISSUE_READ in granted)
        assertFalse("404 应判定无 PR_READ", Permission.PR_READ in granted)
        assertFalse("403 应判定无 NOTIFICATION_READ", Permission.NOTIFICATION_READ in granted)

        assertTrue("有确定结论就算探测完成", result.permissions.resolved)
        assertTrue(result.permissions.isDenied(Permission.ISSUE_READ))
        assertFalse(result.permissions.isDenied(Permission.REPO_READ))
    }

    // ---------------------------------------------------------------- 错误路径

    @Test
    fun `unauthorized token resolves to empty permissions`() = runBlocking {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setHeader("Content-Type", "application/json")
                .setBody("{\"message\":\"Bad credentials\"}"),
        )

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)

        assertNull("401 不应有用户信息", result.user)
        assertNotNull("应带错误说明", result.error)
        assertFalse(result.isOk)
        assertTrue("401 明确无任何权限", result.permissions.granted.isEmpty())
        assertTrue("401 是确定结论，应标记 resolved", result.permissions.resolved)
        // 无效 token 时不写缓存
        assertFalse(CacheLayout.userInfoFile(root, tokenId).exists())
    }

    @Test
    fun `network error stays unresolved so UI hides nothing`() = runBlocking {
        server.shutdown() // 连接直接失败

        val result = probe.probe(tokenId = tokenId, token = tokenClassic)

        assertNull(result.user)
        assertNotNull(result.error)
        assertFalse("网络失败不应标记 resolved", result.permissions.resolved)
        // 需求①的关键约束：未完成态不能隐藏功能
        assertFalse("未完成时不应判定无权限", result.permissions.isDenied(Permission.REPO_READ))
    }

    @Test
    fun `network error falls back to cached envelope`() = runBlocking {
        // 先成功探测一次，留下 INFO.json
        enqueueUser(scopesHeader = "repo")
        val ok = probe.probe(tokenId = tokenId, token = tokenClassic)
        assertTrue(ok.isOk)
        assertTrue(CacheLayout.userInfoFile(root, tokenId).isFile)

        // 再断网探测：应回退到缓存结果，而不是清空
        server.shutdown()
        val failed = probe.probe(tokenId = tokenId, token = tokenClassic)

        assertNotNull("应回退到缓存的用户信息", failed.user)
        assertEquals("octocat", failed.user?.login)
        assertTrue("应回退到缓存的权限", Permission.REPO_READ in failed.permissions.granted)
        assertNotNull(failed.error)
    }

    // ---------------------------------------------------------------- INFO.json 落盘

    @Test
    fun `envelope is written to spec path tmp user Token_ID INFO json`() = runBlocking {
        enqueueUser(scopesHeader = "repo")

        probe.probe(tokenId = tokenId, token = tokenClassic)

        val file = CacheLayout.userInfoFile(root, tokenId)
        assertTrue("tmp/user/{Token_ID}/INFO.json 必须存在", file.isFile)
        assertEquals("INFO.json", file.name)
        assertEquals(tokenId, file.parentFile?.name)
        assertEquals("user", file.parentFile?.parentFile?.name)

        // 信封格式：{"user":{...},"permissions":{...}}
        val obj = Json.parseToJsonElement(file.readText()).jsonObject
        assertNotNull("必须有 user 段", obj["user"])
        assertNotNull("必须有 permissions 段", obj["permissions"])
        assertEquals("octocat", obj["user"]!!.jsonObject["login"]?.jsonPrimitive?.content)

        val perms = obj["permissions"]!!.jsonObject
        assertEquals("true", perms["resolved"]?.jsonPrimitive?.content)
        assertEquals("CLASSIC", perms["tokenKind"]?.jsonPrimitive?.content)
    }

    @Test
    fun `readEnvelope round trips permissions`() = runBlocking {
        enqueueUser(scopesHeader = "repo, notifications, read:user")
        probe.probe(tokenId = tokenId, token = tokenClassic)

        val envelope = probe.readEnvelope(tokenId)
        assertNotNull(envelope)
        assertEquals("octocat", envelope!!.user.login)

        val set = envelope.permissionSet
        assertTrue(Permission.REPO_READ in set.granted)
        assertTrue(Permission.NOTIFICATION_READ in set.granted)
        assertTrue(Permission.USER_READ in set.granted)
        assertTrue(set.resolved)
        assertEquals(TokenKind.CLASSIC, set.tokenKind)
        assertEquals(setOf("repo", "notifications", "read:user"), set.scopes)
    }

    @Test
    fun `readEnvelope returns null when file missing or corrupt`() {
        assertNull(probe.readEnvelope("deadbeef1234"))

        val file = CacheLayout.userInfoFile(root, "deadbeef1234")
        file.parentFile!!.mkdirs()
        file.writeText("not-json-at-all")
        assertNull("损坏的 INFO.json 不应抛异常", probe.readEnvelope("deadbeef1234"))
    }

    // ---------------------------------------------------------------- fake：精确控制探针

    @Test
    fun `probes with all true grant every capability`() = runBlocking {
        val p = ScopeProbe(FakeGitHubApi(Permission.entries.associateWith { true }), root, clock)

        val set = p.fromProbes(TokenKind.FINE_GRAINED, "o", "r")

        assertTrue("全部探针成功应授予全部能力", set.granted.containsAll(Permission.entries))
        assertTrue(set.resolved)
        assertEquals(TokenKind.FINE_GRAINED, set.tokenKind)
        assertEquals(1_700_000_000_000L, set.checkedAtMs)
    }

    @Test
    fun `probes with all false grant nothing but still resolved`() = runBlocking {
        val p = ScopeProbe(FakeGitHubApi(Permission.entries.associateWith { false }), root, clock)

        val set = p.fromProbes(TokenKind.FINE_GRAINED, "o", "r")

        assertTrue("全部明确无权限", set.granted.isEmpty())
        assertTrue("有确定结论就必须 resolved", set.resolved)
        assertTrue(set.isDenied(Permission.REPO_READ))
    }

    @Test
    fun `probes all null stay unresolved so UI hides nothing`() = runBlocking {
        val p = ScopeProbe(FakeGitHubApi(Permission.entries.associateWith { null }), root, clock)

        val set = p.fromProbes(TokenKind.FINE_GRAINED, "o", "r")

        assertTrue(set.granted.isEmpty())
        assertFalse("全部无法判定时不能 resolved", set.resolved)
        assertFalse("未完成时不能隐藏功能", set.isDenied(Permission.REPO_READ))
    }

    @Test
    fun `undecidable write capabilities are not granted`() = runBlocking {
        // 真实 GitHubApiImpl 对 ISSUE_WRITE/PR_WRITE 恒返回 null（写探针会污染数据），
        // 模拟这种「部分能力不可探测」：只读能力可判，写能力无法判定。
        val answers = mapOf(
            Permission.USER_READ to true,
            Permission.REPO_READ to true,
            Permission.ISSUE_READ to true,
            Permission.PR_READ to true,
            Permission.STAR_READ to true,
            Permission.NOTIFICATION_READ to true,
            Permission.SEARCH to true,
            Permission.ISSUE_WRITE to null,
            Permission.PR_WRITE to null,
        )
        val p = ScopeProbe(FakeGitHubApi(answers), root, clock)

        val set = p.fromProbes(TokenKind.FINE_GRAINED, "o", "r")

        assertTrue("只读能力已确认，应 resolved", set.resolved)
        assertTrue(Permission.REPO_READ in set.granted)
        assertFalse("写权限不可探测，保守不授予", Permission.ISSUE_WRITE in set.granted)
        assertFalse("写权限不可探测，保守不授予", Permission.PR_WRITE in set.granted)
    }

    @Test
    fun `probe passes owner and repo through to api`() = runBlocking {
        val fake = FakeGitHubApi(Permission.entries.associateWith { true })
        val p = ScopeProbe(fake, root, clock)

        p.fromProbes(TokenKind.FINE_GRAINED, owner = "acme", repo = "widget")

        assertEquals("acme", fake.lastOwner)
        assertEquals("widget", fake.lastRepo)
        assertEquals("应探测全部能力", Permission.entries.size, fake.probeCalls.size)
    }

    // ---------------------------------------------------------------- 映射表直接单测

    @Test
    fun `fromScopes maps notifications scope independently`() {
        val p = ScopeProbe(FakeGitHubApi(), root, clock)

        val set = p.fromScopes(setOf("notifications"))

        assertTrue(Permission.NOTIFICATION_READ in set.granted)
        assertFalse("只有 notifications 不该授予 REPO_READ", Permission.REPO_READ in set.granted)
        assertTrue(Permission.USER_READ in set.granted)
    }

    @Test
    fun `fromScopes normalizes case and whitespace`() {
        val p = ScopeProbe(FakeGitHubApi(), root, clock)

        val set = p.fromScopes(setOf(" REPO ", "Read:User"))

        assertEquals(setOf("repo", "read:user"), set.scopes)
        assertTrue(Permission.REPO_READ in set.granted)
        assertTrue(Permission.USER_READ in set.granted)
    }

    @Test
    fun `unknown scopes grant only baseline capabilities`() {
        val p = ScopeProbe(FakeGitHubApi(), root, clock)

        val set = p.fromScopes(setOf("read:org", "read:packages", "gist"))

        assertEquals(setOf(Permission.USER_READ, Permission.SEARCH), set.granted)
    }
}

/**
 * 可编程 [GitHubApi] fake：只实现本测试需要的两个方法，其余抛异常。
 *
 * 用「抛异常」而不是静默返回，能确保 [ScopeProbe] 只调用了它该调用的 API。
 */
private class FakeGitHubApi(
    private val probeAnswers: Map<Permission, Boolean?> = emptyMap(),
) : GitHubApi {

    val probeCalls = mutableListOf<Permission>()
    var lastOwner: String? = null
    var lastRepo: String? = null

    override var token: String? = null

    override suspend fun getUser(): ApiResult<MetaPayload<UserInfo>> =
        ApiResult.Success(
            MetaPayload(
                data = UserInfo(login = "octocat", id = 583231),
                meta = ResponseMeta(statusCode = 200, hasOAuthScopesHeader = false),
            ),
        )

    override suspend fun probePermission(
        permission: Permission,
        owner: String?,
        repo: String?,
    ): Boolean? {
        probeCalls += permission
        lastOwner = owner
        lastRepo = repo
        return probeAnswers[permission]
    }

    private fun unused(name: String): Nothing = throw UnsupportedOperationException("$name 不应被调用")

    override suspend fun getUserByLogin(login: String): ApiResult<UserInfo> = unused("getUserByLogin")
    override suspend fun listMyRepos(page: Int, perPage: Int): ApiResult<List<Repo>> = unused("listMyRepos")
    override suspend fun listStarred(page: Int, perPage: Int): ApiResult<List<Repo>> = unused("listStarred")
    override suspend fun getRepo(owner: String, repo: String): ApiResult<Repo> = unused("getRepo")
    override suspend fun listBranches(owner: String, repo: String): ApiResult<List<Branch>> = unused("listBranches")
    override suspend fun listContributors(
        owner: String,
        repo: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<Contributor>> = unused("listContributors")
    override suspend fun listUserRepos(login: String, page: Int, perPage: Int): ApiResult<List<Repo>> = unused("listUserRepos")
    override suspend fun updateRepo(owner: String, repo: String, name: String?, description: String?, private: Boolean?, archived: Boolean?): ApiResult<Repo> = unused("updateRepo")
    override suspend fun deleteRepo(owner: String, repo: String): ApiResult<Unit> = unused("deleteRepo")
    override suspend fun isRepoStarred(owner: String, repo: String): Boolean? = unused("isRepoStarred")
    override suspend fun starRepo(owner: String, repo: String, starred: Boolean): ApiResult<Unit> = unused("starRepo")
    override suspend fun isRepoWatching(owner: String, repo: String): Boolean? = unused("isRepoWatching")
    override suspend fun watchRepo(owner: String, repo: String, watching: Boolean): ApiResult<Unit> = unused("watchRepo")
    override suspend fun forkRepo(owner: String, repo: String): ApiResult<Repo> = unused("forkRepo")
    override suspend fun createIssue(owner: String, repo: String, title: String, body: String): ApiResult<Issue> = unused("createIssue")
    override suspend fun createPull(owner: String, repo: String, title: String, body: String, head: String, base: String): ApiResult<PullRequest> = unused("createPull")
    override suspend fun updateUser(name: String?, bio: String?, company: String?, location: String?, blog: String?): ApiResult<UserInfo> = unused("updateUser")
    override suspend fun getTree(
        owner: String,
        repo: String,
        branch: String,
        recursive: Boolean,
    ): ApiResult<GitTree> = unused("getTree")

    override suspend fun getContents(
        owner: String,
        repo: String,
        path: String,
        ref: String?,
    ): ApiResult<List<ContentEntry>> = unused("getContents")

    override suspend fun listIssues(
        owner: String,
        repo: String,
        state: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<Issue>> = unused("listIssues")

    override suspend fun getIssue(owner: String, repo: String, number: Int): ApiResult<Issue> =
        unused("getIssue")

    override suspend fun listIssueComments(
        owner: String,
        repo: String,
        number: Int,
    ): ApiResult<List<Comment>> = unused("listIssueComments")

    override suspend fun listPulls(
        owner: String,
        repo: String,
        state: String,
        page: Int,
        perPage: Int,
    ): ApiResult<List<PullRequest>> = unused("listPulls")

    override suspend fun getPull(owner: String, repo: String, number: Int): ApiResult<PullRequest> =
        unused("getPull")

    override suspend fun listPullComments(
        owner: String,
        repo: String,
        number: Int,
    ): ApiResult<List<Comment>> = unused("listPullComments")

    override suspend fun searchRepos(query: String, page: Int): ApiResult<SearchReposResponse> =
        unused("searchRepos")

    override suspend fun searchIssues(query: String, page: Int): ApiResult<SearchIssuesResponse> =
        unused("searchIssues")

    override suspend fun searchUsers(query: String, page: Int): ApiResult<SearchUsersResponse> =
        unused("searchUsers")

    override suspend fun listNotifications(): ApiResult<List<Notification>> = unused("listNotifications")
}
