package com.github.catlina.data.api

import com.github.catlina.data.auth.Permission
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * 状态码 -> [ApiResult] 的严格映射，以及 [GitHubApiImpl.probePermission] 的行为。
 *
 * 这两块是任务规格的核心，单独成文件便于逐条对照验收。
 */
class GitHubApiStatusMappingTest {

    private lateinit var server: MockWebServer
    private lateinit var api: GitHubApiImpl

    /** 关掉自动重试，避免失败用例被 OkHttp 重放、打乱 MockWebServer 队列。 */
    private val client: OkHttpClient = OkHttpClient.Builder()
        .retryOnConnectionFailure(false)
        .build()

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        api = GitHubApiImpl(token = "tok", baseUrl = server.url("/").toString(), client = client)
    }

    @After
    fun tearDown() {
        server.close()
    }

    // region ---------- 成功状态码 ----------

    @Test
    fun `200 maps to Success`() = runBlocking {
        server.enqueue(jsonResponse(200, """{"login":"octocat","id":1}"""))

        assertTrue(api.getUser() is ApiResult.Success)
    }

    @Test
    fun `201 maps to Success`() = runBlocking {
        server.enqueue(jsonResponse(201, """{"login":"octocat","id":1}"""))

        assertTrue(api.getUser() is ApiResult.Success)
    }

    @Test
    fun `204 maps to Success with empty list for list endpoints`() = runBlocking {
        server.enqueue(MockResponse().setResponseCode(204))

        val result = api.listMyRepos(1, 30)

        assertTrue(result is ApiResult.Success)
        assertTrue((result as ApiResult.Success).data.isEmpty())
    }

    // endregion

    // region ---------- 401 ----------

    @Test
    fun `401 maps to Unauthorized`() = runBlocking {
        server.enqueue(jsonResponse(401, """{"message":"Bad credentials"}"""))

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.Unauthorized)
    }

    @Test
    fun `401 wins even when rate limit header says zero`() = runBlocking {
        // 状态码优先级：401 先于限流判断。
        server.enqueue(
            jsonResponse(401, """{"message":"Bad credentials"}""")
                .setHeader("X-RateLimit-Remaining", "0"),
        )

        assertTrue(api.getUser() is ApiResult.Unauthorized)
    }

    // endregion

    // region ---------- 403 / 429 限流 ----------

    @Test
    fun `403 with zero remaining maps to RateLimited`() = runBlocking {
        server.enqueue(
            jsonResponse(403, """{"message":"API rate limit exceeded"}""")
                .setHeader("X-RateLimit-Remaining", "0")
                .setHeader("X-RateLimit-Reset", "1700000000"),
        )

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.RateLimited)
        val limited = result as ApiResult.RateLimited
        assertEquals(1_700_000_000L, limited.resetEpochSec)
        assertEquals(0, limited.remaining)
    }

    @Test
    fun `429 with zero remaining maps to RateLimited`() = runBlocking {
        server.enqueue(
            jsonResponse(429, """{"message":"slow down"}""")
                .setHeader("X-RateLimit-Remaining", "0")
                .setHeader("X-RateLimit-Reset", "1700000123"),
        )

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.RateLimited)
        assertEquals(1_700_000_123L, (result as ApiResult.RateLimited).resetEpochSec)
    }

    // endregion

    // region ---------- 403 无权限 ----------

    @Test
    fun `403 without rate limit header maps to NoPermission`() = runBlocking {
        server.enqueue(jsonResponse(403, """{"message":"Must have admin rights"}"""))

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.NoPermission)
    }

    @Test
    fun `403 with nonzero remaining maps to NoPermission`() = runBlocking {
        // 配额还有剩 -> 不是限流，是权限不足。
        server.enqueue(
            jsonResponse(403, """{"message":"Forbidden"}""")
                .setHeader("X-RateLimit-Remaining", "42"),
        )

        assertTrue(api.getUser() is ApiResult.NoPermission)
    }

    // endregion

    // region ---------- 404 / 其它 ----------

    @Test
    fun `404 maps to HttpError 404`() = runBlocking {
        server.enqueue(jsonResponse(404, """{"message":"Not Found"}"""))

        val result = api.getRepo("octocat", "missing")

        assertTrue("实际是 $result", result is ApiResult.HttpError)
        assertEquals(404, (result as ApiResult.HttpError).code)
    }

    @Test
    fun `500 maps to HttpError 500`() = runBlocking {
        server.enqueue(jsonResponse(500, """{"message":"boom"}"""))

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.HttpError)
        assertEquals(500, (result as ApiResult.HttpError).code)
    }

    @Test
    fun `422 maps to HttpError 422`() = runBlocking {
        server.enqueue(jsonResponse(422, """{"message":"Validation Failed"}"""))

        val result = api.getUser()

        assertEquals(422, (result as ApiResult.HttpError).code)
    }

    // endregion

    // region ---------- 网络异常 ----------

    @Test
    fun `connection failure maps to NetworkError`() = runBlocking {
        // 先关掉 server 再请求，必然 IOException。
        server.shutdown()

        val result = api.getUser()

        assertTrue("实际是 $result", result is ApiResult.NetworkError)
    }

    @Test
    fun `aborted connection maps to NetworkError`() = runBlocking {
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.DISCONNECT_AT_START))

        assertTrue(api.getUser() is ApiResult.NetworkError)
    }

    @Test
    fun `read timeout maps to NetworkError`() = runBlocking {
        val impatient = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .readTimeout(200, TimeUnit.MILLISECONDS)
            .build()
        val slowApi = GitHubApiImpl(token = "tok", baseUrl = server.url("/").toString(), client = impatient)
        server.enqueue(
            jsonResponse(200, """{"login":"octocat"}""")
                .setBodyDelay(2, TimeUnit.SECONDS),
        )

        val result = slowApi.getUser()

        assertTrue("实际是 $result", result is ApiResult.NetworkError)
    }

    // endregion

    // region ---------- probePermission：确定性结果 ----------

    @Test
    fun `probe returns true on 2xx`() = runBlocking {
        server.enqueue(jsonResponse(200, """{"login":"octocat"}"""))

        assertEquals(true, api.probePermission(Permission.USER_READ, null, null))
        assertEquals("/user", server.takeRequest().path)
    }

    @Test
    fun `probe returns false on 403`() = runBlocking {
        server.enqueue(jsonResponse(403, """{"message":"Forbidden"}"""))

        assertEquals(false, api.probePermission(Permission.USER_READ, null, null))
    }

    @Test
    fun `probe returns false on 404`() = runBlocking {
        server.enqueue(jsonResponse(404, """{"message":"Not Found"}"""))

        assertEquals(false, api.probePermission(Permission.REPO_READ, "octocat", "gone"))
    }

    @Test
    fun `probe returns null on 5xx`() = runBlocking {
        server.enqueue(jsonResponse(500, """{"message":"boom"}"""))

        assertNull(api.probePermission(Permission.USER_READ, null, null))
    }

    @Test
    fun `probe returns null on network failure`() = runBlocking {
        server.shutdown()

        assertNull(api.probePermission(Permission.USER_READ, null, null))
    }

    @Test
    fun `probe treats rate limited 403 as indeterminate`() = runBlocking {
        // 限流是临时状态：既不能证明有权限也不能证明没权限。
        // 若误判成 false，UI 会把功能永久隐藏，配额恢复后也不会回来。
        server.enqueue(
            jsonResponse(403, """{"message":"API rate limit exceeded"}""")
                .setHeader("X-RateLimit-Remaining", "0"),
        )

        assertNull(api.probePermission(Permission.USER_READ, null, null))
    }

    @Test
    fun `probe treats 429 as indeterminate even without rate limit header`() = runBlocking {
        server.enqueue(jsonResponse(429, """{"message":"slow down"}"""))

        assertNull("429 是稍后重试，不是无权限", api.probePermission(Permission.USER_READ, null, null))
    }

    @Test
    fun `probe distinguishes plain 403 from rate limited 403`() = runBlocking {
        // 配额还有剩 -> 真·无权限。
        server.enqueue(
            jsonResponse(403, """{"message":"Forbidden"}""")
                .setHeader("X-RateLimit-Remaining", "12"),
        )
        assertEquals(false, api.probePermission(Permission.USER_READ, null, null))
    }

    // endregion

    // region ---------- probePermission：写权限与缺上下文 ----------

    @Test
    fun `write permissions are not probeable and send no request`() = runBlocking {
        assertNull(api.probePermission(Permission.ISSUE_WRITE, "octocat", "Hello-World"))
        assertNull(api.probePermission(Permission.PR_WRITE, "octocat", "Hello-World"))

        assertEquals("写权限探针不应发请求", 0, server.requestCount)
    }

    @Test
    fun `repo scoped probes return null without repo context and send no request`() = runBlocking {
        assertNull(api.probePermission(Permission.ISSUE_READ, null, null))
        assertNull(api.probePermission(Permission.PR_READ, null, null))
        assertNull(api.probePermission(Permission.ISSUE_READ, "octocat", null))
        assertNull(api.probePermission(Permission.PR_READ, null, "Hello-World"))

        assertEquals(0, server.requestCount)
    }

    // endregion

    // region ---------- probePermission：每个能力的探针 URL ----------

    @Test
    fun `repo read probe with repo context hits the repo endpoint`() = runBlocking {
        server.enqueue(jsonResponse(200, """{"full_name":"octocat/Hello-World"}"""))

        assertEquals(true, api.probePermission(Permission.REPO_READ, "octocat", "Hello-World"))
        assertEquals("/repos/octocat/Hello-World?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `repo read probe without repo context falls back to user repos`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        assertEquals(true, api.probePermission(Permission.REPO_READ, null, null))
        assertEquals("/user/repos?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `issue read probe hits repo issues`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        assertEquals(true, api.probePermission(Permission.ISSUE_READ, "octocat", "Hello-World"))
        assertEquals("/repos/octocat/Hello-World/issues?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `pr read probe hits repo pulls`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        assertEquals(true, api.probePermission(Permission.PR_READ, "octocat", "Hello-World"))
        assertEquals("/repos/octocat/Hello-World/pulls?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `search probe hits repositories search`() = runBlocking {
        server.enqueue(jsonResponse(200, """{"total_count":0,"items":[]}"""))

        assertEquals(true, api.probePermission(Permission.SEARCH, null, null))
        assertEquals("/search/repositories?q=test&per_page=1", server.takeRequest().path)
    }

    @Test
    fun `notification probe hits notifications`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        assertEquals(true, api.probePermission(Permission.NOTIFICATION_READ, null, null))
        assertEquals("/notifications?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `star probe hits user starred`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        assertEquals(true, api.probePermission(Permission.STAR_READ, null, null))
        assertEquals("/user/starred?per_page=1", server.takeRequest().path)
    }

    @Test
    fun `probe requests carry auth and version headers`() = runBlocking {
        server.enqueue(jsonResponse(200, "[]"))

        api.probePermission(Permission.STAR_READ, null, null)

        val recorded = server.takeRequest()
        assertEquals("Bearer tok", recorded.getHeader("Authorization"))
        assertEquals(GitHubApiImpl.ACCEPT_JSON, recorded.getHeader("Accept"))
        assertEquals(GitHubApiImpl.API_VERSION, recorded.getHeader("X-GitHub-Api-Version"))
    }

    @Test
    fun `probe uses the current token`() = runBlocking {
        api.token = "rotated"
        server.enqueue(jsonResponse(200, "[]"))

        api.probePermission(Permission.STAR_READ, null, null)

        assertEquals("Bearer rotated", server.takeRequest().getHeader("Authorization"))
    }

    /**
     * 覆盖 [Permission] 的每一个取值，确保新增枚举项时这里会强制补上探针语义，
     * 不会悄悄落到某个默认分支。
     */
    @Test
    fun `every permission has an explicit probe outcome`() = runBlocking {
        // 写权限和缺上下文的组合不发请求；其余每种各消耗一个 200 响应。
        val expectedRequestCount = Permission.entries.count {
            it != Permission.ISSUE_WRITE && it != Permission.PR_WRITE
        }
        repeat(expectedRequestCount) { server.enqueue(jsonResponse(200, "[]")) }

        val results: Map<Permission, Boolean?> = Permission.entries.associateWith { permission ->
            api.probePermission(permission, "octocat", "Hello-World")
        }

        assertEquals(expectedRequestCount, server.requestCount)
        assertNull(results[Permission.ISSUE_WRITE])
        assertNull(results[Permission.PR_WRITE])
        // 其余都是可探测的只读能力，200 应判定为有权限。
        results.filterKeys { it != Permission.ISSUE_WRITE && it != Permission.PR_WRITE }
            .forEach { (permission, granted) ->
                assertEquals("$permission 应判定为有权限", true, granted)
            }
    }

    // endregion

    // region ---------- helpers ----------

    private fun jsonResponse(code: Int, body: String): MockResponse = MockResponse()
        .setResponseCode(code)
        .setHeader("Content-Type", "application/json; charset=utf-8")
        .setBody(body)

    // endregion
}
