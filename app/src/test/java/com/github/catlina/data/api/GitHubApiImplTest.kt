package com.github.catlina.data.api

import com.github.catlina.data.model.ContentEntry
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * [GitHubApiImpl] 的请求构造、鉴权头、JSON 解析与响应头元信息测试。
 *
 * 全部走 MockWebServer，不打真实网络。
 */
class GitHubApiImplTest {

    private lateinit var server: MockWebServer
    private lateinit var api: GitHubApiImpl

    /**
     * 关掉自动重试：失败用例（断连）只应发一次请求，否则队列会被第二次 dispatch 打乱。
     */
    private val client: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .build()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = GitHubApiImpl(token = "tok-123", baseUrl = server.url("/").toString(), client = client)
    }

    @After
    fun tearDown() {
        server.close()
    }

    // region ---------- 请求构造 / 鉴权头 ----------

    @Test
    fun `getUser builds expected url and headers`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON))

        val payload = api.getUser().orFail()

        assertEquals("octocat", payload.data.login)
        val recorded = server.takeRequest()
        assertEquals("/user", recorded.path)
        assertEquals("GET", recorded.method)
        assertEquals("Bearer tok-123", recorded.getHeader("Authorization"))
        assertEquals(GitHubApiImpl.ACCEPT_JSON, recorded.getHeader("Accept"))
        assertEquals(GitHubApiImpl.API_VERSION, recorded.getHeader("X-GitHub-Api-Version"))
        assertEquals(GitHubApiImpl.USER_AGENT, recorded.getHeader("User-Agent"))
    }

    @Test
    fun `no Authorization header when token is null or blank`() = runBlocking {
        api.token = null
        server.enqueue(jsonResponse(USER_JSON))
        api.getUser()
        assertNull(server.takeRequest().getHeader("Authorization"))

        api.token = "   "
        server.enqueue(jsonResponse(USER_JSON))
        api.getUser()
        assertNull("空白 token 不应发出鉴权头", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `token is read per request so mutation takes effect`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON))
        api.getUser()
        assertEquals("Bearer tok-123", server.takeRequest().getHeader("Authorization"))

        api.token = "tok-456"
        server.enqueue(jsonResponse(USER_JSON))
        api.getUser()
        assertEquals("Bearer tok-456", server.takeRequest().getHeader("Authorization"))
    }

    @Test
    fun `listMyRepos sends page and per_page`() = runBlocking {
        server.enqueue(jsonResponse("[]"))

        api.listMyRepos(page = 3, perPage = 50)

        assertEquals("/user/repos?page=3&per_page=50", server.takeRequest().path)
    }

    @Test
    fun `per_page is clamped to GitHub maximum`() = runBlocking {
        server.enqueue(jsonResponse("[]"))

        api.listMyRepos(page = 1, perPage = 5_000)

        assertEquals("/user/repos?page=1&per_page=100", server.takeRequest().path)
    }

    @Test
    fun `page below one is clamped`() = runBlocking {
        server.enqueue(jsonResponse("[]"))

        api.listMyRepos(page = 0, perPage = 30)

        assertEquals("/user/repos?page=1&per_page=30", server.takeRequest().path)
    }

    @Test
    fun `getUserByLogin encodes login into a single path segment`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON))

        api.getUserByLogin("octo cat")

        assertEquals("/users/octo%20cat", server.takeRequest().path)
    }

    @Test
    fun `getRepo uses repos owner repo`() = runBlocking {
        server.enqueue(jsonResponse(REPO_JSON))

        val repo = api.getRepo("octocat", "Hello-World").orFail()

        assertEquals("octocat/Hello-World", repo.fullName)
        assertEquals("/repos/octocat/Hello-World", server.takeRequest().path)
    }

    @Test
    fun `getTree passes recursive flag and encodes branch slashes`() = runBlocking {
        server.enqueue(jsonResponse(TREE_JSON))
        api.getTree("octocat", "Hello-World", "feature/x", recursive = true)
        assertEquals(
            "/repos/octocat/Hello-World/git/trees/feature%2Fx?recursive=1",
            server.takeRequest().path,
        )

        server.enqueue(jsonResponse(TREE_JSON))
        api.getTree("octocat", "Hello-World", "main", recursive = false)
        assertEquals("/repos/octocat/Hello-World/git/trees/main", server.takeRequest().path)
    }

    @Test
    fun `searchRepos sends q and page`() = runBlocking {
        server.enqueue(jsonResponse(SEARCH_REPOS_JSON))

        val result = api.searchRepos("kotlin coroutines", page = 2).orFail()

        assertEquals(
            "/search/repositories?q=kotlin%20coroutines&page=2&per_page=30",
            server.takeRequest().path,
        )
        assertEquals(1, result.totalCount)
        assertEquals("Hello-World", result.items.single().name)
    }

    @Test
    fun `listIssues sends state plus paging`() = runBlocking {
        server.enqueue(jsonResponse("[]"))

        api.listIssues("octocat", "Hello-World", state = "all", page = 2, perPage = 10)

        assertEquals(
            "/repos/octocat/Hello-World/issues?page=2&per_page=10&state=all",
            server.takeRequest().path,
        )
    }

    @Test
    fun `base url with trailing slash and custom prefix is normalised`() = runBlocking {
        val prefixed = GitHubApiImpl(
            token = "t",
            baseUrl = server.url("/api/v3/").toString(),
            client = client,
        )
        server.enqueue(jsonResponse(USER_JSON))

        prefixed.getUser()

        assertEquals("/api/v3/user", server.takeRequest().path)
    }

    // endregion

    // region ---------- JSON 解析 ----------

    @Test
    fun `getUser parses fields`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON))

        val user = api.getUser().orFail().data

        assertEquals("octocat", user.login)
        assertEquals(1L, user.id)
        assertEquals("The Octocat", user.name)
        assertEquals(8, user.publicRepos)
        assertEquals("https://example.test/octocat", user.avatarUrl)
    }

    @Test
    fun `listMyRepos parses array`() = runBlocking {
        server.enqueue(jsonResponse(REPOS_JSON))

        val repos = api.listMyRepos(1, 30).orFail()

        assertEquals(2, repos.size)
        assertEquals("octocat/Hello-World", repos[0].fullName)
        assertEquals("octocat", repos[0].ownerLogin)
        assertEquals("Hello-World", repos[0].repoName)
    }

    @Test
    fun `listStarred and listBranches parse arrays`() = runBlocking {
        server.enqueue(jsonResponse(REPOS_JSON))
        assertEquals(2, api.listStarred(1, 30).orFail().size)
        assertEquals("/user/starred?page=1&per_page=30", server.takeRequest().path)

        server.enqueue(jsonResponse(BRANCHES_JSON))
        val branch = api.listBranches("octocat", "Hello-World").orFail().single()
        assertEquals("main", branch.name)
        assertTrue(branch.isProtected)
        assertEquals("abc", branch.commit?.sha)
    }

    @Test
    fun `getContents handles directory array`() = runBlocking {
        server.enqueue(jsonResponse(CONTENTS_DIR_JSON))

        val entries: List<ContentEntry> = api.getContents("o", "r", "src/main", null).orFail()

        assertEquals(2, entries.size)
        assertEquals("/repos/o/r/contents/src/main", server.takeRequest().path)
    }

    @Test
    fun `getContents wraps single file object into list and sends ref`() = runBlocking {
        server.enqueue(jsonResponse(CONTENTS_FILE_JSON))

        val entries = api.getContents("o", "r", "README.md", "dev").orFail()

        assertEquals(1, entries.size)
        assertEquals("README.md", entries.single().name)
        assertEquals("/repos/o/r/contents/README.md?ref=dev", server.takeRequest().path)
    }

    @Test
    fun `getContents tolerates leading and trailing slashes in path`() = runBlocking {
        server.enqueue(jsonResponse(CONTENTS_DIR_JSON))

        api.getContents("o", "r", "/lib/", null)

        assertEquals("/repos/o/r/contents/lib", server.takeRequest().path)
    }

    @Test
    fun `getContents passes large files through without truncating`() = runBlocking {
        // 1MB 以上的文件本条 API 不做拦截：GitHub 对 >1MB 本来就不给 content 字段，
        // 只给 download_url，所以这里只断言 size/downloadUrl 被如实透传、不丢数据。
        val oversized = """{"type":"file","name":"big.bin","path":"big.bin","sha":"s",
            "size":2097152,"download_url":"https://example.test/big.bin"}"""
        server.enqueue(jsonResponse(oversized))

        val entry = api.getContents("o", "r", "big.bin", null).orFail().single()

        assertEquals(2_097_152L, entry.size)
        assertEquals("https://example.test/big.bin", entry.downloadUrl)
        assertNull(">1MB 不应有内联 content", entry.content)
    }

    @Test
    fun `getTree parses entries`() = runBlocking {
        server.enqueue(jsonResponse(TREE_JSON))

        val tree = api.getTree("octocat", "Hello-World", "main").orFail()

        assertEquals("abc", tree.sha)
        assertFalse(tree.truncated)
        val entry = tree.tree.single()
        assertEquals("README.md", entry.path)
        assertEquals("README.md", entry.name)
        assertTrue(entry.isFile)
        assertFalse(entry.isDir)
    }

    @Test
    fun `searchIssues and searchUsers parse their wrappers`() = runBlocking {
        server.enqueue(jsonResponse(SEARCH_ISSUES_JSON))
        assertEquals(1, api.searchIssues("bug").orFail().items.size)

        server.enqueue(jsonResponse(SEARCH_USERS_JSON))
        assertEquals("octocat", api.searchUsers("octo").orFail().items.single().login)
    }

    @Test
    fun `listNotifications parses snake_case updated_at`() = runBlocking {
        server.enqueue(jsonResponse(NOTIFICATIONS_JSON))

        val item = api.listNotifications().orFail().single()

        assertTrue(item.unread)
        assertEquals("Hi", item.subject?.title)
        assertEquals("2024-01-01T00:00:00Z", item.updated)
        assertEquals("octocat/Hello-World", item.repository?.fullName)
        assertEquals("/notifications?page=1&per_page=100", server.takeRequest().path)
    }

    @Test
    fun `issues pulls and comments parse`() = runBlocking {
        server.enqueue(jsonResponse(ISSUE_JSON))
        val issue = api.getIssue("o", "r", 5).orFail()
        assertEquals(5, issue.number)
        assertFalse(issue.isPullRequest)

        server.enqueue(jsonResponse(COMMENTS_JSON))
        assertEquals("hi", api.listIssueComments("o", "r", 5).orFail().single().body)

        server.enqueue(jsonResponse(PULL_JSON))
        val pull = api.getPull("o", "r", 7).orFail()
        assertEquals(7, pull.number)
        assertFalse(pull.draft)

        server.enqueue(jsonResponse("[]"))
        assertEquals(0, api.listPulls("o", "r", "open", 1).orFail().size)

        server.enqueue(jsonResponse(COMMENTS_JSON))
        assertEquals(1, api.listPullComments("o", "r", 7).orFail().size)
    }

    @Test
    fun `unknown json fields are ignored`() = runBlocking {
        server.enqueue(jsonResponse("""{"login":"octocat","brand_new_field":{"deep":[1,2,3]}}"""))

        assertEquals("octocat", api.getUser().orFail().data.login)
    }

    @Test
    fun `missing optional fields fall back to defaults`() = runBlocking {
        server.enqueue(jsonResponse("""{"login":"octocat"}"""))

        val user = api.getUser().orFail().data

        assertEquals("octocat", user.login)
        assertEquals(0, user.publicRepos)
        assertNull(user.name)
    }

    @Test
    fun `empty body on list endpoint yields empty list`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))

        assertTrue(api.listNotifications().orFail().isEmpty())
    }

    @Test
    fun `malformed json surfaces as HttpError instead of throwing`() = runBlocking {
        server.enqueue(jsonResponse("{not json"))

        val result = api.getUser()

        assertTrue("期望失败结果，实际 $result", result is ApiResult.HttpError)
    }

    // endregion

    // region ---------- X-OAuth-Scopes / ResponseMeta ----------

    @Test
    fun `scopes header present with values is parsed`() = runBlocking {
        server.enqueue(
            jsonResponse(USER_JSON)
                .setHeader("X-OAuth-Scopes", "repo, read:user, user:email")
                .setHeader("X-Accepted-OAuth-Scopes", "read:user")
                .setHeader("X-RateLimit-Remaining", "4999")
                .setHeader("X-RateLimit-Reset", "1700000000"),
        )

        val meta = api.getUser().orFail().meta

        assertEquals(setOf("repo", "read:user", "user:email"), meta.scopes)
        assertEquals(setOf("read:user"), meta.acceptedScopes)
        assertEquals(4999, meta.rateLimitRemaining)
        assertEquals(1_700_000_000L, meta.rateLimitReset)
        assertEquals(200, meta.statusCode)
        assertTrue(meta.hasOAuthScopesHeader)
    }

    @Test
    fun `scopes header present but empty means classic token without scopes`() = runBlocking {
        // classic PAT 不带任何 scope 时：头发了，但值是空串。
        server.enqueue(jsonResponse(USER_JSON).addHeader("X-OAuth-Scopes", ""))

        val meta = api.getUser().orFail().meta

        assertTrue("空串也必须算「有该头」", meta.hasOAuthScopesHeader)
        assertTrue(meta.scopes.isEmpty())
    }

    @Test
    fun `scopes header absent means fine-grained token`() = runBlocking {
        // fine-grained PAT：GitHub 根本不发这个头。
        server.enqueue(jsonResponse(USER_JSON))

        val meta = api.getUser().orFail().meta

        assertFalse("完全缺失不能与空串混淆", meta.hasOAuthScopesHeader)
        assertTrue(meta.scopes.isEmpty())
    }

    @Test
    fun `whitespace-only scopes header keeps flag but yields empty set`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON).addHeader("X-OAuth-Scopes", "  "))

        val meta = api.getUser().orFail().meta

        assertTrue(meta.hasOAuthScopesHeader)
        assertTrue(meta.scopes.isEmpty())
    }

    @Test
    fun `trailing comma in scopes header does not produce empty entry`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON).addHeader("X-OAuth-Scopes", "repo,,"))

        assertEquals(setOf("repo"), api.getUser().orFail().meta.scopes)
    }

    @Test
    fun `missing rate limit headers fall back to defaults`() = runBlocking {
        server.enqueue(jsonResponse(USER_JSON))

        val meta = api.getUser().orFail().meta

        assertEquals(-1, meta.rateLimitRemaining)
        assertEquals(0L, meta.rateLimitReset)
    }

    @Test
    fun `non numeric rate limit headers fall back to defaults`() = runBlocking {
        server.enqueue(
            jsonResponse(USER_JSON)
                .setHeader("X-RateLimit-Remaining", "lots")
                .setHeader("X-RateLimit-Reset", "soon"),
        )

        val meta = api.getUser().orFail().meta

        assertEquals(-1, meta.rateLimitRemaining)
        assertEquals(0L, meta.rateLimitReset)
    }

    // endregion

    // region ---------- helpers / fixtures ----------

    private fun jsonResponse(body: String): MockResponse = MockResponse()
        .setResponseCode(200)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    companion object {
        private const val USER_JSON =
            """{"login":"octocat","id":1,"name":"The Octocat","public_repos":8,"avatar_url":"https://example.test/octocat"}"""
        private const val REPO_JSON =
            """{"id":1,"name":"Hello-World","full_name":"octocat/Hello-World","owner":{"login":"octocat"}}"""
        private const val REPOS_JSON = """[
            {"id":1,"name":"Hello-World","full_name":"octocat/Hello-World","owner":{"login":"octocat"}},
            {"id":2,"name":"Spoon-Knife","full_name":"octocat/Spoon-Knife","owner":{"login":"octocat"}}
        ]"""
        private const val BRANCHES_JSON = """[{"name":"main","commit":{"sha":"abc"},"protected":true}]"""
        private const val TREE_JSON =
            """{"sha":"abc","truncated":false,"tree":[{"path":"README.md","mode":"100644","type":"blob","sha":"def","size":10}]}"""
        private const val CONTENTS_DIR_JSON = """[
            {"type":"file","name":"a.kt","path":"src/main/a.kt","sha":"1","size":3},
            {"type":"dir","name":"res","path":"src/main/res","sha":"2","size":0}
        ]"""
        private const val CONTENTS_FILE_JSON =
            """{"type":"file","name":"README.md","path":"README.md","sha":"1","size":12,"content":"aGVsbG8="}"""
        private const val SEARCH_REPOS_JSON =
            """{"total_count":1,"incomplete_results":false,"items":[{"id":1,"name":"Hello-World","full_name":"octocat/Hello-World"}]}"""
        private const val SEARCH_ISSUES_JSON = """{"total_count":1,"items":[{"id":1,"number":3,"title":"Bug"}]}"""
        private const val SEARCH_USERS_JSON = """{"total_count":1,"items":[{"login":"octocat","id":1}]}"""
        private const val NOTIFICATIONS_JSON = """[
            {"id":"1","unread":true,"reason":"mention","subject":{"title":"Hi","type":"Issue"},
             "repository":{"full_name":"octocat/Hello-World"},
             "updated_at":"2024-01-01T00:00:00Z"}
        ]"""
        private const val ISSUE_JSON = """{"id":1,"number":5,"title":"Bug","state":"open"}"""
        private const val COMMENTS_JSON = """[{"id":1,"body":"hi","user":{"login":"octocat"}}]"""
        private const val PULL_JSON = """{"id":1,"number":7,"title":"PR","state":"open","draft":false}"""
    }

    // endregion
}

/** 断言为 [ApiResult.Success] 并取出数据，失败时把实际结果打进断言消息。 */
internal fun <T> ApiResult<T>.orFail(): T {
    assertTrue("期望 Success，实际是 $this", this is ApiResult.Success)
    return (this as ApiResult.Success<T>).data
}
